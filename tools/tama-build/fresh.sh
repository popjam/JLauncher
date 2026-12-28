#!/bin/bash
set -uo pipefail
dir=$1
branch=$2
[ -z "${TAMA_STALE_OK:-}" ] || exit 0
[ -e "$dir/.git" ] || exit 0
cd "$dir" || exit 1
export GIT_TERMINAL_PROMPT=0 GIT_SSH_COMMAND="${GIT_SSH_COMMAND:-ssh -o BatchMode=yes -o ConnectTimeout=10}"
git -c http.lowSpeedLimit=1000 -c http.lowSpeedTime=15 fetch -q origin "+refs/heads/$branch:refs/remotes/origin/$branch" 2>/dev/null ||
    echo "Tama: couldn't reach GitHub, comparing $dir with the last origin/$branch it saw" >&2
git rev-parse -q --verify "origin/$branch" >/dev/null || exit 0
git merge-base --is-ancestor "origin/$branch" HEAD && exit 0
if [ "$(git branch --show-current)" = "$branch" ] && [ -z "$(git status --porcelain --untracked-files=no)" ] &&
    git merge -q --ff-only "origin/$branch" 2>/dev/null; then
    echo "Tama: updated $dir to origin/$branch" >&2
    exit 0
fi
echo "The phone build needs an up-to-date Tama: $dir is $(git rev-list --count "HEAD..origin/$branch") commits behind origin/$branch and couldn't be updated by itself. An older pet version may not open newer saves. Bring it up to date, then build again (TAMA_STALE_OK=1 builds anyway)." >&2
exit 1
