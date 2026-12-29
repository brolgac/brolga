#!/usr/bin/env python3
"""Owner's disposable root-container test: python3 tests/tls/privileged.py --container COMPILER.
Temporarily adds a test CA to the default bundle, restoring its bytes in finally.
Never run this on a host: the container must permit set-ID execution and have setpriv.
"""
import json
import os
import pathlib
import ssl
import subprocess
import sys
import tempfile

root=pathlib.Path(__file__).resolve().parents[2]
assert len(sys.argv)==3 and sys.argv[1]=='--container' and os.getuid()==0 and os.geteuid()==0
compiler=pathlib.Path(sys.argv[2]).resolve()
with tempfile.TemporaryDirectory(prefix='brolga-setid-') as temporary:
    folder=pathlib.Path(temporary); folder.chmod(0o755)
    classes=folder/'classes'
    subprocess.run(['javac','-proc:none','-d',str(classes),str(root/'tests/tls/TlsPrivilege.java')],check=True,capture_output=True)
    plain=folder/'plain'; privileged=folder/'privileged'
    subprocess.run([str(compiler),'--no-project','-cp',str(classes),'--main=TlsPrivilege','-o',str(plain)],check=True,capture_output=True)
    privileged.write_bytes(plain.read_bytes()); os.chown(privileged,0,0); privileged.chmod(0o4755)
    plain.chmod(0o755)
    server=subprocess.Popen(['python3',str(root/'tests/tls/servers.py'),str(folder/'certs')],stdin=subprocess.PIPE,stdout=subprocess.PIPE)
    try:
        port=json.loads(server.stdout.readline())['good']
        cert=folder/'certs/root.pem'; cert.chmod(0o644); (folder/'certs').chmod(0o755)
        environment=dict(os.environ)
        for key in ['OPENSSL_CONF','OPENSSL_CONF_INCLUDE','SSL_CERT_FILE','SSL_CERT_DIR']:
            environment.pop(key,None)
        def run(binary,accepted,env,label):
            result=subprocess.run(['setpriv','--reuid=65534','--regid=65534','--clear-groups',str(binary),str(port),str(accepted).lower()],env=env,capture_output=True,text=True,timeout=60)
            assert result.returncode==0,(label,result.stdout,result.stderr)
            assert result.stdout==('accepted\n' if accepted else 'refused\n'),result.stdout
            print(label+': '+result.stdout.strip(),flush=True)
        roots=dict(environment,SSL_CERT_FILE=str(cert))
        run(plain,True,roots,'ordinary SSL_CERT_FILE')
        run(privileged,False,roots,'set-id SSL_CERT_FILE ignored')
        bundle=pathlib.Path(os.environ.get("TLS_TEST_DEFAULT_CA", ssl.get_default_verify_paths().openssl_cafile))
        existed=bundle.exists(); before=bundle.read_bytes() if existed else b''
        try:
            bundle.write_bytes(before+b'\n'+cert.read_bytes())
            config=folder/'openssl.cnf'
            config.write_text('openssl_conf = initialization\n[initialization]\nssl_conf = tls\n[tls]\nsystem_default = policy\n[policy]\nMinProtocol = TLSv1.3\n')
            config.chmod(0o644)
            configuration=dict(environment,OPENSSL_CONF=str(config))
            run(plain,False,configuration,'ordinary OPENSSL_CONF')
            run(privileged,True,configuration,'set-id OPENSSL_CONF ignored')
        finally:
            if existed: bundle.write_bytes(before)
            else: bundle.unlink()
        print('PASS: default roots and configuration ignore the set-id caller environment',flush=True)
    finally:
        server.kill(); server.wait()
