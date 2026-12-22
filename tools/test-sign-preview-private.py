# Test signing admission with synthetic ZIP and mocked tools. No cryptography or real key.
import hashlib,os,pty,subprocess,tempfile,zipfile
from pathlib import Path
script=Path(__file__).resolve().with_name('sign-preview-private.sh')
expected='e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb'
with tempfile.TemporaryDirectory(prefix='lacreme-mock-sign-') as d:
  root=Path(d)
  bin=root/'bin';bin.mkdir()
  for name,content in {
    'aapt':'''#!/bin/bash
printf "package: name='br.com.helena.mobile.preview' versionCode='%s' versionName='0.8.7'\n" "${MOCK_CODE:-60}"
printf "application-label:'laCreme'\nnative-code: 'arm64-v8a'\n"
''',
    'zipalign':'''#!/bin/bash
exit "${MOCK_ALIGN_FAIL:-0}"
''',
    'apksigner':'''#!/bin/bash
if [[ $1 == sign ]]; then
  while [[ $1 != --out ]]; do shift; done
  cp "$3" "$2"
  if [[ ${MOCK_TAMPER:-0} == 1 ]]; then
    python3 - "$2" <<'MOCKPY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1],"a") as z:z.writestr("assets/helena-bridge.zip","tampered")
MOCKPY
  fi
  exit 0
fi
[[ ${!#} == *ASSINADO.apk || ${!#} == */signed.apk ]] || exit 1
if [[ ${MOCK_FINAL_FAIL:-0} == 1 && ${!#} == *ASSINADO.apk ]]; then exit 1; fi
printf 'Verified using v2 scheme (APK Signature Scheme v2): %s\n' "${MOCK_V2:-true}"
printf 'Signer #1 certificate SHA-256 digest: %s\n' "${MOCK_FINGERPRINT:-EXPECTED}"
if [[ ${MOCK_MULTIPLE:-0} == 1 ]]; then printf 'Signer #2 certificate SHA-256 digest: EXPECTED\n'; fi
'''.replace('EXPECTED',expected)
  }.items():
    p=bin/name;p.write_text(content);p.chmod(0o755)
  apk=root/'unsigned.apk'
  with zipfile.ZipFile(apk,'w') as z:
    for name in ('classes.dex','assets/helena-bridge.zip','assets/Helena_Genesis_v1.0.zip','lib/arm64-v8a/libhelena_local.so'): z.writestr(name,'synthetic '+name)
  digest=hashlib.sha256(apk.read_bytes()).hexdigest()
  def test(label,want,overrides=None,wrong_hash=False,public_key=False,no_tty=False,mode=0o600):
    home=root/label;home.mkdir();key=home/'dummy.p12';key.write_text('synthetic, NOT a key');key.chmod(mode)
    if public_key: key=root/'outside';key.write_text('mock');key.chmod(0o600)
    env={**{k:v for k,v in os.environ.items() if not k.startswith(('LACREME_SIGNING_','MOCK_'))},'HOME':str(home),'PATH':str(bin)+':'+os.environ['PATH'],**(overrides or {})}
    args=['bash',str(script),str(apk),'0'*64 if wrong_hash else digest,str(key),'0.8.7','60']
    if no_tty:r=subprocess.run(args,env=env,stdin=subprocess.DEVNULL,capture_output=True)
    else:
      a,b=pty.openpty()
      try:r=subprocess.run(args,env=env,stdin=b,capture_output=True)
      finally:os.close(a);os.close(b)
    exists=(home/'lacreme-apk-private/laCreme_0.8.7_60_ASSINADO.apk').exists()
    assert (r.returncode==0)==want and exists==want,(label,r.returncode,r.stdout,r.stderr,exists)
    print(label,'PASS')
  test('happy-mock',True)
  test('bad-sha',False,wrong_hash=True)
  test('wrong-cert',False,{'MOCK_FINGERPRINT':'0'*64})
  test('wrong-version',False,{'MOCK_CODE':'59'})
  test('bad-alignment',False,{'MOCK_ALIGN_FAIL':'1'})
  test('outside-home',False,public_key=True)
  test('insecure-mode',False,mode=0o644)
  test('noninteractive',False,no_tty=True)
  test('signing-env-present',False,{'LACREME_SIGNING_ALIAS':'fake'})

  test('altered-asset',False,{'MOCK_TAMPER':'1'})
  test('v2-missing',False,{'MOCK_V2':'false'})
  test('multi-signers',False,{'MOCK_MULTIPLE':'1'})
  test('verify-after-move',False,{'MOCK_FINAL_FAIL':'1'})
