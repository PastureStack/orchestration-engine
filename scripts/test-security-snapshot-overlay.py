"""Exercise the real closed snapshot parser and the single installer owner."""
from pathlib import Path
import os,re,shlex,shutil,subprocess,tempfile,unittest

ROOT=Path(__file__).resolve().parent.parent
SOURCE=(ROOT/'scripts/install-ubuntu-security-updates.sh').read_text()
START=SOURCE.index('test "$(grep -c')
BLOCK=SOURCE[START:SOURCE.index('tmp=$(mktemp -d)',START)]


class OverlayTest(unittest.TestCase):
    def parse(self,text):
        with tempfile.TemporaryDirectory() as directory:
            p=Path(directory)/'lock';p.write_text(text,encoding='utf-8',newline='\n')
            path=p.as_posix()
            if os.name=='nt':path='/'+path[0].lower()+path[2:]
            return subprocess.run([shutil.which('sh') or '/bin/sh','-c','set -eu\nlock='+shlex.quote(path)+'\n'+BLOCK+'\nprintf "%s|%s" "$snapshot" "$suites"\n'],capture_output=True,text=True,timeout=10)

    def test_old_and_current_locks_use_their_declared_signed_snapshots(self):
        for file,suites in [('ubuntu-security-packages.lock','resolute-updates resolute-security'),('ubuntu-current-security.lock','resolute-security')]:
            text=(ROOT/file).read_text();expected=re.search(r'^# Official Ubuntu 26.04 security/updates snapshot: (\d{8}T\d{6}Z)$',text,re.M)[1]
            result=self.parse(text);self.assertEqual(result.returncode,0,result.stderr);self.assertEqual(result.stdout,expected+'|'+suites)
        current=(ROOT/'ubuntu-current-security.lock').read_text()
        stamp=re.search(r'^# Official Ubuntu 26.04 security/updates snapshot: (.+)$',current,re.M)[1]
        self.assertIn("UBUNTU_APT_CURRENT_SECURITY_SNAPSHOT='"+stamp+"'",(ROOT/'ubuntu-apt.lock').read_text())

    def test_missing_duplicate_injected_or_foreign_suite_metadata_rejected(self):
        header='# Official Ubuntu 26.04 security/updates snapshot: 20261129T000000Z\n'
        for text in ('',header+header,header.replace('Z','Z;evil'),header+'# Snapshot suites: foreign\n',header+'# Snapshot suites: resolute-security\n# Snapshot suites: resolute-security\n'):
            result=self.parse(text);self.assertNotEqual(result.returncode,0)

    def test_both_build_recipes_apply_the_current_overlay_after_the_legacy_overlay(self):
        old = 'sh /usr/local/bin/install-ubuntu-security-updates /licenses/ubuntu-security-packages.lock'
        current = 'sh /usr/local/bin/install-current-ubuntu-security-updates /licenses/ubuntu-current-security.lock'
        for name in ('Dockerfile', 'Dockerfile.dapper'):
            source = (ROOT/name).read_text()
            self.assertEqual(source.count(current), 1)
            self.assertLess(source.index(old), source.index(current))
            self.assertIn('COPY ubuntu-current-security.lock /licenses/ubuntu-current-security.lock', source)
            self.assertIn('expected=$(sed -n "s/^${package}=//p" /licenses/ubuntu-current-security.lock)', source)

    def test_current_wrapper_cannot_own_a_second_unfrozen_install_path(self):
        wrapper=(ROOT/'scripts/install-current-ubuntu-security-updates.sh').read_text()
        self.assertIn('exec /bin/sh /usr/local/bin/install-ubuntu-security-updates "$@"',wrapper)
        for text in ('apt-get','apt_security','archive.ubuntu.com','--allow-downgrades'):self.assertNotIn(text,wrapper)
        self.assertIn('APT_CONFIG="$tmp/security.conf"',SOURCE)
        self.assertIn('install-snapshot-packages install -y --only-upgrade --no-install-recommends --no-remove',SOURCE)

    def test_actual_wrapper_handles_the_existing_nonexecutable_copy_and_preserves_arguments(self):
        with tempfile.TemporaryDirectory() as directory:
            target=Path(directory)/'shared';target.write_text('#!/bin/sh\nset -eu\ntest "$#" -eq 2\nprintf "%s|%s" "$1" "$2"\n',newline='\n');target.chmod(0o644)
            path=target.as_posix()
            if os.name=='nt':path='/'+path[0].lower()+path[2:]
            wrapper=(ROOT/'scripts/install-current-ubuntu-security-updates.sh').read_text().replace('/usr/local/bin/install-ubuntu-security-updates',shlex.quote(path))
            result=subprocess.run([shutil.which('sh') or '/bin/sh','-c',wrapper,'fixture','lock with spaces','trusted-ca'],capture_output=True,text=True,timeout=10)
            self.assertEqual(result.returncode,0,result.stderr);self.assertEqual(result.stdout,'lock with spaces|trusted-ca')


if __name__=='__main__':unittest.main()
