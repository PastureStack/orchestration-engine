#!/bin/sh
# Same-series official micro-updates. Never install a package just for a scan.
set -eu
test "$#" -eq 2 || { echo 'usage: security-updates LOCK TRUSTED_CA_BUNDLE' >&2; exit 2; }
lock=$1
trusted_ca=$2
. /etc/os-release
test "$ID:$VERSION_ID" = ubuntu:26.04
test -s "$lock"
test -s "$trusted_ca"
test "$(grep -c '^# Official Ubuntu 26.04 security/updates snapshot:' "$lock")" -eq 1
snapshot=$(sed -n 's|^# Official Ubuntu 26.04 security/updates snapshot: \([0-9]\{8\}T[0-9]\{6\}Z\)$|\1|p' "$lock")
printf '%s\n' "$snapshot" | grep -Eq '^[0-9]{8}T[0-9]{6}Z$'
suites=$(sed -n 's/^# Snapshot suites: //p' "$lock")
case "$suites" in
    '') suites='resolute-updates resolute-security' ;;
    'resolute-security') ;;
    *) echo 'Unsupported snapshot suites' >&2; exit 1 ;;
esac
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
dpkg-query -W -f='${binary:Package}\t${db:Status-Status}\n' | LC_ALL=C sort > "$tmp/before"
set --
while IFS= read -r entry || test -n "$entry"; do
    case "$entry" in ''|'#'*) continue;; esac
    case "$entry" in *[!a-zA-Z0-9.:+~=_-]*) echo "Invalid lock entry" >&2; exit 1;; esac
    package=${entry%%=*}
    version=${entry#*=}
    test "$package" != "$version"
    status=$(dpkg-query -W -f='${db:Status-Status}' "$package" 2>/dev/null || true)
    test "$status" = installed || continue
    installed=$(dpkg-query -W -f='${Version}' "$package")
    # A newer base may already contain the fix; never downgrade it.
    dpkg --compare-versions "$installed" ge "$version" && continue
    set -- "$@" "$entry"
done < "$lock"
if test "$#" -gt 0; then
    mkdir -p "$tmp/lists/partial"
    printf 'Types: deb\nURIs: https://snapshot.ubuntu.com/ubuntu/%s\nSuites: %s\nComponents: main\nSigned-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg\nSnapshot: no\n' "$snapshot" "$suites" > "$tmp/security.sources"
    # One native configuration is shared by signed-index update, the exact URI
    # planner and the final no-download solver. No global APT source is changed.
    for path in "$tmp" "$trusted_ca"; do
        case "$path" in /*) ;; *) exit 1;; esac
        case "$path" in *[!a-zA-Z0-9_./+~-]*) exit 1;; esac
    done
    (umask 077; printf '%s\n' \
        "Dir::Etc::sourcelist \"$tmp/security.sources\";" \
        "Dir::State::lists \"$tmp/lists\";" \
        "Dir::Cache::pkgcache \"$tmp/pkgcache.bin\";" \
        "Dir::Cache::srcpkgcache \"$tmp/srcpkgcache.bin\";" \
        'Dir::Etc::sourceparts "-";' \
        "Acquire::https::CaInfo \"$trusted_ca\";" \
        'Acquire::https::Verify-Peer "true";' \
        'Acquire::https::Verify-Host "true";' \
        'Acquire::AllowInsecureRepositories "false";' \
        'APT::Get::AllowUnauthenticated "false";' \
        'Acquire::Retries "5";' > "$tmp/security.conf")
    apt_security() {
        APT_CONFIG="$tmp/security.conf" apt-get "$@"
    }
    apt_security update --error-on=any
    DEBIAN_FRONTEND=noninteractive APT_CONFIG="$tmp/security.conf" \
        install-snapshot-packages install -y --only-upgrade --no-install-recommends --no-remove "$@"
fi
while IFS= read -r entry || test -n "$entry"; do
    case "$entry" in ''|'#'*) continue;; esac
    package=${entry%%=*}
    version=${entry#*=}
    status=$(dpkg-query -W -f='${db:Status-Status}' "$package" 2>/dev/null || true)
    test "$status" = installed || continue
    dpkg --compare-versions "$(dpkg-query -W -f='${Version}' "$package")" ge "$version"
done < "$lock"
dpkg-query -W -f='${binary:Package}\t${db:Status-Status}\n' | LC_ALL=C sort > "$tmp/after"
# A security micro-update must not add/remove packages or change installed status.
cmp "$tmp/before" "$tmp/after"
printf 'UBUNTU_SECURITY_MICRO_UPDATES_OK\n'
