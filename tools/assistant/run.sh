#!/usr/bin/env bash
main() {
  local here stamp
  here="$(cd "$(dirname "$(readlink -f "$0")")/../.." && pwd)"
  stamp="$(git -C "$here" rev-parse --absolute-git-dir)/tools-refreshed"
  if [ "$(basename "$here")" = "jl-tools" ] && [ -z "$(find "$stamp" -mmin -5 2>/dev/null)" ]; then
    if timeout 10 git -C "$here" fetch -q origin master 2>/dev/null; then
      git -C "$here" checkout -q --detach FETCH_HEAD 2>/dev/null && touch "$stamp"
    fi
  fi
  local tool="$1"
  shift
  exec python3 "$here/tools/$tool.py" "$@"
}
main "$@"
exit
