//! Starts a server again and again and measures each start, from inside the server's container.
//!
//! usage: cold time PORT SERVER_CPUS OWN_CPU RUNS REQUESTS COMMAND...
//!        cold answers PORT SERVER_CPUS OWN_CPU ORDERS COMMAND...
//!        cold trouble PORT SERVER_CPUS OWN_CPU COMMAND...
//!
//! The server gets a port as its last argument. CPUS are separated by commas.
//!
//! `time` prints a line of JSON for each start. `answers` prints every answer's bytes. `trouble`
//! prints what a client sees when a request fails, when a client stalls or leaves, and on SIGTERM.

use std::env;
use std::io::{self, ErrorKind, Read, Write};
use std::net::{Shutdown, TcpStream};
use std::os::unix::process::{CommandExt, ExitStatusExt};
use std::process::{Child, Command, Stdio};
use std::thread::sleep;
use std::time::{Duration, Instant};

extern "C" {
    fn sched_setaffinity(pid: i32, size: usize, mask: *const u64) -> i32;
    fn kill(pid: i32, signal: i32) -> i32;
}

const SIGTERM: i32 = 15;

fn pin(cpus: &str) -> io::Result<()> {
    let mut mask = 0u64;
    for cpu in cpus.split(',') {
        mask |= 1 << cpu.parse::<u32>().expect("a CPU number");
    }
    // SAFETY: the mask is a live u64 and its size is given in bytes.
    match unsafe { sched_setaffinity(0, 8, &mask) } {
        0 => Ok(()),
        _ => Err(io::Error::last_os_error()),
    }
}

struct Server {
    child: Child,
    port: u16,
    started: Instant,
}

impl Server {
    fn start(command: &[String], port: u16, cpus: &str) -> Server {
        let cpus = cpus.to_string();
        let mut server = Command::new(&command[0]);
        server.args(&command[1..]).arg(port.to_string()).stdout(Stdio::null());
        // SAFETY: `pin` makes one system call; its parsing allocates nothing.
        unsafe { server.pre_exec(move || pin(&cpus)) };
        let started = Instant::now();
        let child = server.spawn().expect("the server starts");
        Server { child, port, started }
    }

    /// A connection, as soon as the server takes one.
    fn connect(&mut self) -> TcpStream {
        loop {
            match TcpStream::connect(("127.0.0.1", self.port)) {
                Ok(socket) => {
                    socket.set_nodelay(true).expect("a TCP socket");
                    return socket;
                }
                Err(_) => {
                    if let Some(status) = self.child.try_wait().expect("the server is a child") {
                        panic!("the server ended before it took a connection: {status}");
                    }
                    assert!(self.started.elapsed().as_secs() < 30, "the server takes no connection");
                    sleep(Duration::from_micros(50));
                }
            }
        }
    }

    /// The value of a line of /proc/PID/status, in KiB.
    fn memory(&self, key: &str) -> u64 {
        let status = std::fs::read_to_string(format!("/proc/{}/status", self.child.id())).expect("the server runs");
        let line = status.lines().find(|line| line.starts_with(key)).expect("the kernel reports it");
        line.split_whitespace().nth(1).expect("a number").parse().expect("a number")
    }

    /// Sends SIGTERM and returns the milliseconds until the server has ended, and how it ended.
    fn stop(mut self) -> (f64, String) {
        let asked = Instant::now();
        // SAFETY: the child has not been waited for, so its id is still its own.
        unsafe { kill(self.child.id() as i32, SIGTERM) };
        let status = self.child.wait().expect("the server is a child");
        let how = match (status.code(), status.signal()) {
            (Some(code), _) => format!("exit code {code}"),
            (None, signal) => format!("signal {}", signal.expect("one of the two")),
        };
        (asked.elapsed().as_secs_f64() * 1e3, how)
    }
}

fn ask(socket: &mut TcpStream, path: &str) {
    let request = format!("GET {path} HTTP/1.1\r\nHost: localhost\r\n\r\n");
    socket.write_all(request.as_bytes()).expect("the server reads");
}

/// One whole answer, whose length its Content-Length gives.
fn answer(socket: &mut TcpStream) -> Vec<u8> {
    let mut got = Vec::with_capacity(4096);
    let mut part = [0u8; 16384];
    loop {
        let count = socket.read(&mut part).expect("an answer");
        assert!(count > 0, "the server closed the connection within an answer");
        got.extend_from_slice(&part[..count]);
        if let Some(head) = got.windows(4).position(|four| four == b"\r\n\r\n") {
            let text = String::from_utf8_lossy(&got[..head]).to_ascii_lowercase();
            let length = text.lines().find_map(|line| line.strip_prefix("content-length:")).expect("a length");
            if got.len() == head + 4 + length.trim().parse::<usize>().expect("a length") {
                return got;
            }
        }
    }
}

/// What comes back until the server closes the connection or `limit` has passed.
fn outcome(socket: &mut TcpStream, limit: Duration) -> String {
    let asked = Instant::now();
    let mut got = Vec::new();
    let mut part = [0u8; 4096];
    let end = loop {
        let left = limit.saturating_sub(asked.elapsed());
        if left.is_zero() {
            break format!("still open after {} s", limit.as_secs());
        }
        socket.set_read_timeout(Some(left)).expect("a limit above zero");
        match socket.read(&mut part) {
            Ok(0) => break "closed".to_string(),
            Ok(count) => got.extend_from_slice(&part[..count]),
            Err(e) if matches!(e.kind(), ErrorKind::WouldBlock | ErrorKind::TimedOut) => {}
            Err(e) => break format!("{:?}", e.kind()),
        }
    };
    let seconds = asked.elapsed().as_secs_f64();
    format!("{:?}, {end} (after {seconds:.1} s)", String::from_utf8_lossy(&got))
}

fn time(command: &[String], port: u16, cpus: &str, runs: u16, requests: usize) {
    for run in 0..runs {
        let mut server = Server::start(command, port + run, cpus);
        let mut socket = server.connect();
        let connected = server.started.elapsed();
        ask(&mut socket, "/orders/1");
        answer(&mut socket);
        let first = server.started.elapsed();
        let memory_first = server.memory("VmRSS:");

        let mut latencies = Vec::with_capacity(requests);
        for order in 0..requests {
            let path = format!("/orders/{}", order + 2);
            let asked = Instant::now();
            ask(&mut socket, &path);
            answer(&mut socket);
            latencies.push(asked.elapsed().as_nanos() as u64 / 1000);
        }
        let (memory_last, memory_peak) = (server.memory("VmRSS:"), server.memory("VmHWM:"));
        let (stopped, how) = server.stop();
        println!(
            "{{\"connected_ms\": {:.3}, \"first_ms\": {:.3}, \"memory_first_kib\": {memory_first}, \
             \"memory_last_kib\": {memory_last}, \"memory_peak_kib\": {memory_peak}, \
             \"stop_ms\": {stopped:.3}, \"stop\": \"{how}\", \"latencies_us\": {latencies:?}}}",
            connected.as_secs_f64() * 1e3,
            first.as_secs_f64() * 1e3,
        );
    }
}

fn answers(command: &[String], port: u16, cpus: &str, orders: usize) {
    let mut server = Server::start(command, port, cpus);
    let mut socket = server.connect();
    let mut out = io::stdout().lock();
    for order in 0..orders {
        ask(&mut socket, &format!("/orders/{order}"));
        out.write_all(&answer(&mut socket)).expect("stdout takes it");
        out.write_all(b"\n").expect("stdout takes it");
    }
    server.stop();
}

fn trouble(command: &[String], port: u16, cpus: &str) {
    let second = Duration::from_secs(1);
    let mut server = Server::start(command, port, cpus);
    let good = |server: &mut Server| {
        let mut socket = server.connect();
        ask(&mut socket, "/orders/1");
        if answer(&mut socket).starts_with(b"HTTP/1.1 200") { "answered" } else { "refused" }
    };

    for (what, request) in [
        ("The handler throws", "GET /orders/abc HTTP/1.1\r\nHost: localhost\r\n\r\n"),
        ("No handler for the path", "GET /nothing HTTP/1.1\r\nHost: localhost\r\n\r\n"),
        ("Not a request", "nonsense\r\n\r\n"),
    ] {
        let mut socket = server.connect();
        socket.write_all(request.as_bytes()).expect("the server reads");
        println!("{what}: {}", outcome(&mut socket, 3 * second));
        println!("{what}, next request: {}", good(&mut server));
    }

    for _ in 0..100 {
        let mut socket = server.connect();
        ask(&mut socket, "/orders/1");
        socket.shutdown(Shutdown::Both).expect("it is connected");
    }
    println!("100 clients leave without reading, next request: {}", good(&mut server));

    let mut stalled = server.connect();
    stalled.write_all(b"GET /orders/1 HTTP/1.1\r\nHost: loc").expect("the server reads");
    println!("A client stalls within its request, next request: {}", good(&mut server));
    println!("A client stalls within its request: {}", outcome(&mut stalled, 45 * second));

    let mut idle = server.connect();
    ask(&mut idle, "/orders/1");
    answer(&mut idle);
    let mut half = server.connect();
    half.write_all(b"GET /orders/1 HTTP/1.1\r\nHost: loc").expect("the server reads");
    let (stopped, how) = server.stop();
    println!("SIGTERM with an idle and a stalled client: {how} after {stopped:.0} ms");
    println!("SIGTERM, idle client: {}", outcome(&mut idle, second));
}

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    let text: Vec<&str> = args.iter().map(String::as_str).collect();
    let [mode, port, cpus, own, rest @ ..] = &text[..] else { panic!("see the usage at the top of cold.rs") };
    let port = port.parse().expect("a port");
    pin(own).expect("the container may use this CPU");
    let command = |skip: usize| &args[4 + skip..];
    match *mode {
        "time" => {
            let (runs, requests) = (rest[0].parse().expect("a count"), rest[1].parse().expect("a count"));
            time(command(2), port, cpus, runs, requests);
        }
        "answers" => answers(command(1), port, cpus, rest[0].parse().expect("a count")),
        "trouble" => trouble(command(0), port, cpus),
        _ => panic!("see the usage at the top of cold.rs"),
    }
}
