"""Execute the actual grouped builder download against controlled transports."""
import hashlib,os,re,shutil,subprocess,sys,tempfile,unittest
from pathlib import Path
R=Path(__file__).resolve().parents[1]
REL='com/google/guava/guava/33.7.2-jre/guava-33.7.2-jre.jar'
CACHE='https://maven-central.storage-download.googleapis.com/maven2/'+REL
CENTRAL='https://repo.maven.apache.org/maven2/'+REL
SHA='b530942257fb935f8b2cfaa5f8eb5bd59c555fd8e8d01b8ce98912e077ea606c'
PAYLOAD=b'Controlled Guava transport fixture; not a JAR.'
def block(name):
 s=(R/name).read_text();m=re.search(r'(?m)^RUN \(curl[^\n]* /tmp/guava-33\.7\.2-jre\.jar [^\n]*\n     curl[^\n]*\n    echo [^\n]*\| sha256sum -c -',s)
 if not m:raise AssertionError('Grouped exact Guava transport and SHA256 required')
 return m[0][4:]
class VerifiedGuavaDownloadTests(unittest.TestCase):
 def run_block(self,name,mode):
  command=block(name)
  with tempfile.TemporaryDirectory() as tmp:
   p=Path(tmp);out=(p/'guava.jar').as_posix();log=p/'calls'
   env=dict(os.environ,TEST_MODE=mode,TEST_LOG=log.as_posix(),TEST_PYTHON=Path(sys.executable).as_posix())
   prefix=r'''
set -eu
curl() {
 previous=''; destination=''; url=''
 for value in "$@"; do
  if [ "$previous" = '-o' ]; then destination="$value"; fi
  previous="$value"; url="$value"
 done
 printf '%s\n' "$url" >> "$TEST_LOG"
 case "$TEST_MODE:$url" in all-fail:*|fallback:*storage-download*|fallback-bad:*storage-download*) return 22 ;; esac
 case "$TEST_MODE" in primary-bad|fallback-bad) printf corrupt > "$destination" ;; *) printf 'Controlled Guava transport fixture; not a JAR.' > "$destination" ;; esac
}
sha256sum() {
 "$TEST_PYTHON" -c 'import hashlib,pathlib,sys; sha,p=sys.stdin.readline().strip().split("  ",1);sys.exit(0 if hashlib.sha256(pathlib.Path(p).read_bytes()).hexdigest()==sha else 1)'
}
'''
   script=prefix+command.replace('/tmp/guava-33.7.2-jre.jar',out).replace(SHA,hashlib.sha256(PAYLOAD).hexdigest())
   r=subprocess.run([shutil.which('sh'),' -c'.strip(),script],env=env,capture_output=True,timeout=15)
   return r.returncode,log.read_text().splitlines()
 def test_actual_builders_use_closed_origins_version_and_unchanged_hash(self):
  for name in ('Dockerfile','Dockerfile.dapper'):
   b=block(name);self.assertEqual(re.findall(r'"(https://[^\"]+)"',b),[CACHE,CENTRAL]);self.assertIn(SHA,b);self.assertNotIn('--insecure',b);self.assertEqual(b.count('--retry 2'),2)
 def test_cache_success_does_not_consume_central(self):
  for n in ('Dockerfile','Dockerfile.dapper'):self.assertEqual(self.run_block(n,'primary'),(0,[CACHE]))
 def test_transport_failure_can_use_only_exact_official_central(self):
  for n in ('Dockerfile','Dockerfile.dapper'):self.assertEqual(self.run_block(n,'fallback'),(0,[CACHE,CENTRAL]))
 def test_any_checksum_mismatch_fails_without_trying_to_hide_it(self):
  for n in ('Dockerfile','Dockerfile.dapper'):
   for mode,expected in (('primary-bad',[CACHE]),('fallback-bad',[CACHE,CENTRAL])):
    code,calls=self.run_block(n,mode);self.assertNotEqual(code,0);self.assertEqual(calls,expected)
 def test_both_transport_failures_fail_closed(self):
  for n in ('Dockerfile','Dockerfile.dapper'):
   code,calls=self.run_block(n,'all-fail');self.assertNotEqual(code,0);self.assertEqual(calls,[CACHE,CENTRAL])
if __name__=='__main__':unittest.main()
