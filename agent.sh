#!/bin/sh
# Gets Emptiness for the app: the newest one from GitHub, or another one, by where it is and by its branch. CPUS limits
# how many processors may build it.
set -eu

from=${1:-https://github.com/AntinomyLabs/Emptiness.git}
[ ! -d "$from" ] || from=$(cd "$from" && pwd)
cd "$(dirname "$0")"

[ -d parts/agent ] || git init --quiet parts/agent
git -C parts/agent fetch --quiet --depth 1 "$from" "${2:-main}"
git -C parts/agent checkout --quiet --force --detach FETCH_HEAD
./check.sh parts/agent

# Those one can sign in to, each by its command and by its name, for the list in the app. A server of one's own is only
# there for whoever has named it.
mkdir -p parts/assets
core=parts/agent/crates/core/src
awk -F '"' '/^const ID: &str = / { id = $2 } /fn name\(&self\)/ { getline; if (id != "server") print id, $2 }' \
    $core/provider/*.rs > parts/assets/providers
[ "$(grep -c '^[a-z][a-z0-9-]* .' parts/assets/providers)" = "$(sed -n '/^pub fn all()/,/];/p' $core/provider.rs | grep -c Arc::new)" ] || {
    echo "agent.sh no longer finds the providers in $core/provider" >&2
    exit 1
}

commit=$(git -C parts/agent rev-parse --short=7 HEAD)
if [ ! -f parts/lib/arm64-v8a/libemptiness.so ] || [ "$commit" != "$(cat parts/agent-commit 2> /dev/null)" ]; then
    docker run --rm --cpus "${CPUS:-0}" -v "$PWD/parts/agent":/src:ro -v "$PWD/parts":/out \
        -v emptiness-android-build:/build rust:1-alpine sh /src/scripts/build-linux.sh inside
    mkdir -p parts/lib/arm64-v8a
    mv parts/emptiness-aarch64 parts/lib/arm64-v8a/libemptiness.so
    rm parts/emptiness-x86_64
    echo "$commit" > parts/agent-commit
fi
echo "Emptiness $commit"
