#!/bin/sh
# The shared signed-snapshot installer owns planning, payload integrity and no-remove updates.
set -eu
exec /usr/local/bin/install-ubuntu-security-updates "$@"
