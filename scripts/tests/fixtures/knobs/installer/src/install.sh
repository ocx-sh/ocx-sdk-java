#!/bin/sh
# Fixture installer. OCX_INSTALL_* in prose is a prefix, not a knob.
version="${OCX_INSTALL_VERSION:-latest}"
[ -n "$OCX_INSTALL_QUIET" ] || echo "installing"
[ -n "$OCX_NO_MODIFY_PATH" ] || echo "$HOME/bin" >> "$GITHUB_PATH"
# Test-only hook, no knob row on purpose.
bin="${OCX_TESTING_INSTALL_BINARY:-}"
