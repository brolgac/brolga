#!/usr/bin/env python3
"""Run with job (exclusive). Arguments: prepared native binary and Java class directory."""
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import time
root=pathlib.Path(__file__).resolve().parents[2]
binary=pathlib.Path(sys.argv[1]).resolve()
classes=pathlib.Path(sys.argv[2]).resolve()
with tempfile.TemporaryDirectory() as temporary:
    folder=pathlib.Path(temporary)
    server=subprocess.Popen(['python3',str(root/'tests/tls/benchmark-server.py'),str(folder/'certs')],stdout=subprocess.PIPE)
    try:
        port=json.loads(server.stdout.readline())['port']
        environment=dict(os.environ,SSL_CERT_FILE=str(folder/'certs/root.pem'))
        jvm=['java','-XX:-UsePerfData','-Djava.security.properties='+str(folder/'certs/oracle.security'),'-Djavax.net.ssl.trustStore='+str(folder/'certs/trust.p12'),'-Djavax.net.ssl.trustStorePassword=changeit','-cp',str(classes),'TlsBenchmark',str(port)]
        for label,command in [('brolga',[str(binary),str(port)]),('JVM',jvm)]:
            print(label,flush=True)
            result=subprocess.run(command,env=environment,capture_output=True,text=True,timeout=180)
            print(result.stdout,end='',flush=True); print(result.stderr,end='',flush=True)
            result.check_returncode()
        # Allocator instrumentation is a separate run, outside throughput comparisons.
        memory=folder/'memory.so'
        subprocess.run(['cc','-shared','-fPIC','-Wall','-Wextra','-Werror',str(root/'tests/tls/memory.c'),'-ldl','-o',str(memory)],check=True)
        print('brolga instrumented OpenSSL allocations',flush=True)
        result=subprocess.run([str(binary),str(port)],env=dict(environment,LD_PRELOAD=str(memory),TLS_MEMORY_LIBRARY=str(memory)),capture_output=True,text=True,timeout=180)
        print(result.stdout+result.stderr,end='',flush=True); result.check_returncode()
        url=f'https://localhost:{port}'
        curl=['curl','--silent','--show-error','--noproxy','*','--cacert',str(folder/'certs/root.pem')]
        def run(label,args):
            before=time.monotonic_ns(); result=subprocess.run(curl+args,capture_output=True,timeout=120)
            elapsed=time.monotonic_ns()-before
            result.check_returncode()
            print(f'curl {label}_ns={elapsed}',flush=True)
        small=[]
        for _ in range(1000): small+=['-o',os.devnull,url+'/small']
        run('small_1000_wall',small)
        run('download_100MB_wall',['-o',os.devnull,url+'/down'])
        upload=folder/'upload'
        with upload.open('wb') as stream:
            for _ in range(100): stream.write(b'*'*1_000_000)
        run('upload_100MB_wall',['-o',os.devnull,'-H','Expect:','--data-binary','@'+str(upload),url+'/up'])
    finally:
        server.terminate(); server.wait()
