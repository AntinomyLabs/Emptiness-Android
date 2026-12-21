#!/bin/sh
# Gets what the app carries, on any computer with Docker: Debian with a few tools, and proot, which runs programs in it
# without root. Puts them in parts, where the build of the app looks for them.
set -eu

if [ "${1:-}" != inside ]; then
    cd "$(dirname "$0")"
    mkdir -p parts
    exec docker run --rm --platform linux/arm64 -v "$PWD/parts.sh":/parts.sh:ro -v "$PWD/parts":/out \
        debian:stable-slim sh /parts.sh inside
fi

# The system. What is installed here is what the agent finds on the phone.
export DEBIAN_FRONTEND=noninteractive
echo 'APT::Install-Recommends "false";' > /etc/apt/apt.conf.d/emptiness
apt-get -qq update
apt-get -qq install ca-certificates curl git less nano openssh-client procps python3 python3-pip python3-venv tzdata > /dev/null
printf '[global]\nbreak-system-packages = true\nroot-user-action = ignore\n' > /etc/pip.conf
# Android lets no app read these two. Some programs count the processors in the first.
mkdir -p /usr/local/share/proc
{
    echo 'cpu  0 0 0 0 0 0 0 0 0 0'
    for n in 0 1 2 3; do echo "cpu$n 0 0 0 0 0 0 0 0 0 0"; done
    printf 'intr 0\nctxt 0\nbtime 0\nprocesses 1\nprocs_running 1\nprocs_blocked 0\n'
} > /usr/local/share/proc/stat
echo '0.00 0.00 0.00 1/1 1' > /usr/local/share/proc/loadavg
rm -rf /var/lib/apt/lists/* /var/cache/* /var/log/* /tmp/*

# An app may not make hard links, so every file is a file of its own. The names of hosts and servers are those of this
# container.
mkdir -p /out/assets /out/lib/arm64-v8a
tar -C / --one-file-system --hard-dereference --mode=u+rw --sort=name --exclude=./.dockerenv --exclude='./root/*' \
    --exclude=./etc/hostname --exclude=./etc/hosts --exclude=./etc/resolv.conf -czf /out/debian.unfinished .
mv /out/debian.unfinished /out/assets/debian.tgz

# proot, in the form Termux keeps for Android. An app can only run files that are named like libraries.
fetch() { curl -sSf --retry 5 --retry-all-errors "$@"; }
packages=https://packages.termux.dev/apt/termux-main
fetch "$packages/dists/stable/main/binary-aarch64/Packages" > /tmp/index
for name in proot libtalloc libandroid-shmem; do
    field() { awk -v name="$name" -v key="$1:" '/^Package:/ { here = $2 == name } here && $1 == key { print $2 }' /tmp/index; }
    fetch "$packages/$(field Filename)" > "/tmp/$name.deb"
    echo "$(field SHA256)  /tmp/$name.deb" | sha256sum --check --quiet
    dpkg-deb --extract "/tmp/$name.deb" /tmp/termux
    echo "$name $(field Version)"
done
cd /tmp/termux/data/data/com.termux/files/usr
cp libexec/proot/loader /out/lib/arm64-v8a/libproot_loader.so
cp lib/libtalloc.so.2 /out/lib/arm64-v8a/libtalloc.so
cp lib/libandroid-shmem.so /out/lib/arm64-v8a/
cp bin/proot /out/lib/arm64-v8a/libproot.so # the last one: build.sh looks for it
chmod 755 /out/lib/arm64-v8a/*.so
ls -l /out/assets /out/lib/arm64-v8a
