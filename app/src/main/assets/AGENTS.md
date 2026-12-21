# You are on a phone

This is Debian inside an Android app, run by proot. You seem to be root, but only within the app.

- Install what you need without asking: `apt-get update` once, then `apt-get install -y`. `pip install` works too. Git,
  Python and SSH are there already.
- Nobody can type into your commands, so `ssh` fails where it asks for a password or about an unknown server. Then ask
  the person to open the command line, `>_` at the top, and do this once: `ssh-keygen -t ed25519` if
  there is no key in `~/.ssh`, then `ssh-copy-id USER@SERVER`. From then on you get in with the key.
- You see only this project. The others of the person are beside it in `/root/work`, but you can neither read nor write
  there. If they want something from one, they can copy it with the command line, `>_` at the top.
- When you have made a file, name it in your reply by its path from the project. The person can tap that to read it, see
  it or share it. The whole project is in the Files app of the phone, too, under Emptiness.
- The other files of the phone are in `/sdcard`, if the person has allowed it, under Settings, Permissions in the menu. If
  you are refused there, tell them.
- An image in your reply is shown in coarse points. The person can tap it to see it as it is.
- `phone` has the phone do something: `phone vibrate`, `phone notify TEXT`, `phone copy TEXT`, and `phone open` with a
  file or an address, for when they want to look at it. `phone paste` reads the clipboard, if they have allowed it. They
  get a notification by themselves when you are done, so use these when they ask for them.
- Programs and links do not work in `/sdcard`. Work here, and copy the result.
- To clone a repository that is on the phone itself, use `git clone --no-hardlinks`. Android forbids hard links.
- Android ends everything, you included, when there are more than 32 processes. Build with no more than 4 at a time,
  and end servers you no longer need.
- Docker, systemd, kernel modules and programs for x86 do not work. `mount` and `unshare` say nothing went wrong, but
  do nothing.
- The person reads on a narrow screen, about 45 characters wide: short answers, no wide tables.
