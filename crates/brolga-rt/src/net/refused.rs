//! The socket entries of a system that has no sockets here. A build for it refuses every use of
//! one, so none of these is called.

use crate::gc::JrtObjectHeader;

pub(crate) fn reset() {}

fn refused() -> ! {
    panic!("a build for this system refuses sockets")
}

macro_rules! refuse {
    ($($name:ident($($parameter:ty),*) $(-> $result:ty)?;)*) => {
        $(
            #[unsafe(no_mangle)]
            pub extern "C" fn $name($(_: $parameter),*) $(-> $result)? {
                refused()
            }
        )*
    };
}

type Array = *mut JrtObjectHeader;

refuse! {
    jrt_set_io_paths(*const u8);
    jrt_selector_create() -> i64;
    jrt_selector_release(i64);
    jrt_selector_interest(i64, i64, i32) -> i32;
    jrt_selector_wakeup(i64);
    jrt_selector_query(i64, Array, i64) -> i32;
    jrt_net_iov_max() -> i32;
    jrt_net_connect_now(i64, Array, i32, i32) -> i32;
    jrt_net_finish_connect(i64) -> i32;
    jrt_net_accept_now(i64, Array, Array) -> i64;
    jrt_net_channel_read_now(i64, Array, i32, i32) -> i32;
    jrt_net_channel_send_now(i64, Array, i32, i32, i32) -> i32;
    jrt_net_channel_send(i64, Array, i32, i32, i32) -> i32;
    jrt_net_open(i32) -> i64;
    jrt_net_urgent(i64, Array, i32) -> i32;
    jrt_net_half_close(i64, i32) -> i32;
    jrt_net_shutdown(i64, i32) -> i32;
    jrt_names_lookup(Array, i32) -> i32;
    jrt_names_reverse(Array, i32) -> i32;
    jrt_names_answer(Array);
    jrt_names_host(Array) -> i32;
    jrt_names_error(i32, Array) -> i32;
    jrt_interfaces_list() -> i32;
    jrt_interfaces_copy(Array);
    jrt_net_bind(i64, Array, i32, i32) -> i32;
    jrt_net_listen(i64, i32) -> i32;
    jrt_net_accept(i64, i32, i32, Array, Array) -> i64;
    jrt_net_connect(i64, Array, i32, i32, i32, i32) -> i32;
    jrt_net_read(i64, Array, i32, i32, i32, i32) -> i32;
    jrt_net_write(i64, Array, i32, i32, i32) -> i32;
    jrt_net_write_now(i64, Array, i32, i32) -> i32;
    jrt_net_available(i64) -> i32;
    jrt_net_readable(i64) -> i32;
    jrt_net_close(i64) -> i32;
    jrt_net_name(i64, i32, Array, Array) -> i32;
    jrt_net_set_option(i64, i32, i32) -> i32;
    jrt_net_get_option(i64, i32) -> i64;
}
