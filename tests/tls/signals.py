#!/usr/bin/env python3
"""Run after compiling TlsSignal for JSSE, optimized/unoptimized AOT, and optionally JIT."""
import json
import os
import pathlib
import signal
import subprocess
import sys
import tempfile
import time

root = pathlib.Path(__file__).resolve().parents[2]
compiler = pathlib.Path(sys.argv[1]).resolve()
# A second argument names the runtime library, where it is not beside the compiler.
runtime = ['--runtime=' + sys.argv[2]] if len(sys.argv) > 2 else []
with tempfile.TemporaryDirectory() as temporary:
    folder = pathlib.Path(temporary)
    classes = folder / 'classes'
    subprocess.run(['javac','-proc:none','-d',str(classes),str(root/'tests/tls/TlsSignal.java')],check=True)
    binaries=[]
    for opt in [False,True]:
        binary=folder/('opt' if opt else 'unopt')
        command=[str(compiler),'--no-project','-cp',str(classes),'--main=TlsSignal','-o',str(binary)]+runtime
        if not opt: command+=['--opt-java=off']
        subprocess.run(command,check=True,capture_output=True)
        binaries.append((binary.name,[str(binary)]))
    server=subprocess.Popen(['python3',str(root/'tests/tls/socket-server.py'),str(folder/'certs')],stdin=subprocess.PIPE,stdout=subprocess.PIPE)
    try:
        ports=json.loads(server.stdout.readline())
        jvm=['java','-XX:-UsePerfData','-Djavax.net.ssl.trustStore='+str(folder/'certs/trust.p12'),'-Djavax.net.ssl.trustStorePassword=changeit','-cp',str(classes),'TlsSignal']
        commands=[('JVM',jvm)]+binaries+[('JIT',[str(compiler),'--no-project','-cp',str(classes),'--main=TlsSignal','--run','--'])]
        for mode in ['handshake','read']:
            port=ports['silent' if mode=='handshake' else 'normal']
            for label,command in commands:
                # Under AddressSanitizer: the program ends with its connection open, which the leak checker
                # would report, as only Java objects hold that memory and it does not look there.
                asan=os.environ.get('ASAN_OPTIONS','')+':detect_leaks=0'
                child=subprocess.Popen(command+[mode,str(port)],env=dict(os.environ,SSL_CERT_FILE=str(folder/'certs/root.pem'),ASAN_OPTIONS=asan),stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
                try:
                    assert child.stdout.readline()=='ready\n', child.communicate(timeout=60)
                    time.sleep(.2)
                    child.send_signal(signal.SIGTERM)
                    out,err=child.communicate(timeout=60)
                    assert child.returncode in (-signal.SIGTERM,128+signal.SIGTERM),(label,child.returncode,out,err)
                    assert out=='hook\n' and not err,(label,out,err)
                    print(f'{mode} {label}: hook; exit SIGTERM',flush=True)
                finally:
                    if child.poll() is None: child.kill(); child.wait()
    finally:
        server.kill(); server.wait()
