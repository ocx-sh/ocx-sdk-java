#!/usr/bin/env bash
# Run the scripts tests and `gradle_run.py help` on a Windows host from WSL.
usage() {
  cat <<'USAGE'
Usage: OCX_WINTEST_DIR=<windows path> scripts/wintest.sh [--dry-run]

Stages the tracked tree under OCX_WINTEST_DIR (a Windows path, e.g. C:\work\ocx-sdk-java-wintest) and runs, through
cmd.exe there: `python -m unittest discover -s scripts/tests`, then `python scripts/gradle_run.py --legs 25 help`.

  OCX_WINTEST_DIR  required; Windows staging directory. Everything in it is deleted and replaced on every run. It
                   must lie at least three levels below the drive root and its last component must contain
                   `wintest`, e.g. C:\Users\me\ocx-sdk-java-wintest
  OCX_WINTEST_CMD  optional; the cmd.exe to use (default /mnt/c/Windows/System32/cmd.exe)
  --dry-run        print the commands instead of running them
  --check-stage P  only test the staging guard on the WSL path P (/mnt/c/...), then exit

Exit: 0 pass or skipped (no cmd.exe, or no `ocx` on the Windows host), 1 test failure, 2 usage error or a staging
path the guard refuses.
USAGE
}
set -euo pipefail

# The stage is deleted before every run, so refuse anything but a dedicated directory: at least three
# components below the drive mount, the last one containing `wintest` (C:\Users and C:\ never qualify).
stage_guard() {
  local stage=${1%/} rel base
  case "$stage" in /mnt/?/*) rel=${stage#/mnt/?/} ;; *) rel= ;; esac
  base=${rel##*/}
  case "/$rel/" in */../* | */./*) rel= ;; esac
  if [ -z "$rel" ] || [ "$(printf '%s' "$rel" | awk -F/ '{ print NF }')" -lt 3 ] || [[ "$base" != *wintest* ]]; then
    echo "wintest: OCX_WINTEST_DIR must be a Windows directory at least three levels below the drive root whose last component contains 'wintest' (got '$1')" >&2
    exit 2
  fi
}

dry=0
case "${1:-}" in
  "") ;;
  --dry-run) dry=1; shift ;;
  --check-stage) [ "$#" -eq 2 ] || { usage >&2; exit 2; }; stage_guard "$2"; echo "wintest: stage path accepted"; exit 0 ;;
  -h | --help) usage; exit 0 ;;
  *) usage >&2; exit 2 ;;
esac
[ "$#" -eq 0 ] || { usage >&2; exit 2; }

if [ -z "${OCX_WINTEST_DIR:-}" ]; then
  echo "wintest: OCX_WINTEST_DIR is not set" >&2
  usage >&2
  exit 2
fi

cmd=${OCX_WINTEST_CMD:-/mnt/c/Windows/System32/cmd.exe}
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
# OCX_WINTEST_DIR may be a Windows path or its /mnt/<drive> form; cmd.exe needs the Windows one.
windir=$OCX_WINTEST_DIR
if command -v wslpath >/dev/null 2>&1; then windir=$(wslpath -w "$(wslpath -u "$OCX_WINTEST_DIR")"); fi
line="cd /d \"$windir\" && python -m unittest discover -s scripts/tests && python scripts/gradle_run.py --legs 25 help"
run=("$cmd" /c "$line")

if [ "$dry" = 1 ]; then
  if command -v wslpath >/dev/null 2>&1; then stage_guard "$(wslpath -u "$OCX_WINTEST_DIR")"; fi
  echo "delete everything below \"\$(wslpath -u '$OCX_WINTEST_DIR')\", creating it if absent"
  echo "git -C '$root' ls-files -z | tar -C '$root' --null -T - -cf - | tar -C <staged path> -xf -"
  echo "$cmd /c '$line'"
  exit 0
fi

if [ ! -x "$cmd" ] && ! command -v "$cmd" >/dev/null 2>&1; then
  echo "skipped: cmd.exe not found"
  exit 0
fi
if ! "$cmd" /c "where ocx" >/dev/null 2>&1; then
  echo "skipped: ocx not found on the Windows host"
  exit 0
fi

# Windows processes cannot use a \\wsl$ cwd, so the tree is staged on a Windows drive.
stage=$(wslpath -u "$OCX_WINTEST_DIR")
stage_guard "$stage"
mkdir -p "$stage"
find "$stage" -mindepth 1 -maxdepth 1 -exec rm -rf {} +
# Tracked files only: untracked and ignored paths (build output, worktrees) never reach the stage.
git -C "$root" ls-files -z | tar -C "$root" --null --ignore-failed-read -T - -cf - | tar -C "$stage" -xf -

if "${run[@]}"; then
  echo "wintest: passed"
else
  echo "wintest: FAILED" >&2
  exit 1
fi
