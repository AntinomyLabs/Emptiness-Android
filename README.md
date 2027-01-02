<p align="center"><strong>Emptiness for Android</strong> is a small coding agent that runs on your phone.</p>

<p align="center">
  <img src=".github/screens.png" alt="The first screen, the moon drawn by a script the agent has written, and the command line below the conversation" width="100%" />
</p>

The app runs [Emptiness](https://github.com/AntinomyLabs/Emptiness), the coding agent for the terminal, and brings its own Debian with git, Python and SSH. The agent works there as it does on a computer: it writes code, runs it, and installs whatever else it needs. You do not have to root the phone.

Works with Claude, OpenAI and DeepSeek models.

> [!NOTE]
> There is no sandbox as on macOS. Commands stay inside the app, but there they can do nearly everything, and read the key you sign in with. Use a key of its own for the phone, with a limit. More under [What commands can do](#what-commands-can-do).

## Quickstart

You need a phone with Android 11 or newer and a 64-bit ARM processor, as nearly all have.

1. On the phone, download [`emptiness.apk`](https://github.com/AntinomyLabs/Emptiness-Android/releases/latest/download/emptiness.apk), about 100 MB, and open it. Android asks whether your browser may install apps.
2. The app asks for what it needs, above all to go on in the background.
3. Tap "Sign in" and choose a provider: an API key, or your ChatGPT account with a paid plan, for which your browser opens.

Once a day, when you open it, the app asks GitHub whether there is a newer version. A dot on the menu button then tells you, and the menu leads to the download. Install it over the one you have: everything in the app stays. To look at once, tap "Check for updates" in the settings.

To build it yourself, see [Development](#development).

## Usage

### Projects and conversations

A project is a folder. The conversations in it share its files, and each is a process of its own, so several can work at once. A conversation sees no other project. The command line sees all of them, in `/root/work`, so use that to copy something from one to another. Tap `☰` for the list:

| | |
|---|---|
| `＋` | Begin a conversation in this project |
| `>_` | Open a command line in its folder |
| Tap | Go to a conversation, or on with an earlier one |
| Long press | Give it another name, end it, or delete it when it is not open |
| Long press on a project | Delete it, with its files and conversations |
| Search, at the bottom | Only the projects and conversations with that in their name |

On a tablet, or a phone that unfolds, the list stays beside the conversation, and `☰` hides it.

A ring marks what is open, and a dot what is at work. When something is done that you are not looking at, it gets a `✓`, `☰` gets a dot, and with the app out of sight a notification shows the beginning of the answer. You can reply in it.

The top of the screen says which project and which conversation you are in. A long press on the icon of the app begins a new conversation, or opens the command line, in the project you used last.

"Exit" in the menu, or in the notification that stays while something is open, ends everything. Conversations are kept.

Work goes on while you use another app, once you have allowed it under "Permissions" in the settings. Some makers have a second setting for that, with names such as background activity or auto-start. The app notices when the phone has stopped it all the same, tells you for how long, and leads you there. When the phone has ended a conversation in the middle of its work, a notification says so, and sending goes on with it.

### Writing

Write in the field at the bottom, with any keyboard. `↑` sends; without a message it is the Enter key. While the agent works it is a stop button, until you write something. On a keyboard that is connected, Enter sends, and Shift+Enter begins a new line. Begin with `/` for the commands: those that fit are listed while you write. In this list and others, tap an entry to go to it, and tap it again to choose it. The input line of Emptiness itself only shows when there is something in it that is not in the field, such as a message that `/undo` took back. A new message takes its place.

After an answer, that line can hold a guess of what you want to say next, in grey. Tap it to take it, then `↑` to send it. `/guess` turns that off.

`/btw` and a question asks something on the side, while the work goes on. It opens a small window below the conversation, and what you write goes there until you tap "(ESC) CLOSE" in it. On the phone it answers from what it knows of the conversation, and looks nothing up.

The button beside the field adds pictures and other files to your next message. Tap a picture there to see it whole, and `×` to take something out again. You can also share them, or a text, from another app. They are copied into `images` and `files` in the project, pictures no larger than a model can use. With DeepSeek, `deepseek-flash` can see pictures and `deepseek-v4-pro` cannot. Other files it opens with what it has or installs.

When the agent asks something, the answers are buttons below the conversation, and in the notification if you are not looking. Where there is little room, as above the keyboard, tap them in the conversation itself.

Tap an address to open it, and a picture to see it whole. Tap the name of a file, such as one the agent wrote, to read it here, open it in another app or share it. A long press in the terminal selects text. "Copy the last answer" in the menu copies it as the model wrote it, without the line breaks of the screen.

New output is followed only at the end. Scroll up, and what you read stays where it is until you scroll back, tap `↓` or send something. `↑` above that goes to your message before.

The app is light or dark as the phone is. "Appearance" in the settings keeps it at one of the two.

### Files

The projects are in the phone's Files app too, under Emptiness, and in every app where you choose a file. Copy files into a project there, or open what the agent made with any app. The rest of the app's folder, with your sign-in, is not there. A project itself is deleted in the app, which first ends what runs in it.

When the app is on its side, the field and the last lines have the room above the keyboard to themselves.

### The command line beside it

`>_` at the top opens the command line of the project below the conversation, to run something yourself while the agent works. Drag the bar between them, or have the command line on the whole screen. The field and the keys are for the one you tapped last, and each keeps what you were writing. "Ask about it" puts what the command line shows into your message.

### The phone

The model, and you in the command line, can have the phone do a few things:

| | |
|---|---|
| `phone vibrate [MILLISECONDS]` | Vibrate |
| `phone notify TEXT` | Show a notification |
| `phone copy TEXT` | Put text on the clipboard |
| `phone paste` | Read the clipboard, once you have allowed it in the settings |
| `phone open FILE` or `ADDRESS` | Open a file of the project, or a web page, in another app. While you look at something else, a notification asks first |

### Servers

The agent can work on a server over SSH, but it cannot type a password. Open a command line with `>_` and give the server a key, once:

```shell
ssh-keygen -t ed25519
ssh-copy-id USER@SERVER
```

From then on both of you get in. The agent can do there whatever that user can, so give it a user with no more rights than it needs.

## What commands can do

There is no sandbox as on macOS. Android keeps commands inside the app, but within it they can do nearly everything: read the sign-in, the SSH keys and what was said in other conversations, and use the network. The folders of other projects are hidden from them. That prevents mistakes, but it would not stop a program that is made to get around it. Linux has means for such limits, Landlock and user namespaces, but the kernel of Android 15 is built without them.

- They reach the app's own folder and the network, and nothing of other apps. "Files on this phone" under "Permissions" in the settings opens the phone's shared files to them, as `/sdcard`. Without it, Android still shows them the names of the folders there, and lets them save files of their own.
- The agent may search the web without asking. What it searches for goes to [Parallel](https://parallel.ai). `/sandbox search off` has it ask first.
- `apt-get`, `pip` and the like work as on a computer. Docker, system services and programs for x86 do not.
- "Reset Debian" in the settings removes everything that was installed. Projects, conversations, the sign-in and SSH keys stay. An update of the app brings a newer Debian only after a reset.
- Uninstalling the app deletes all of it.
- `/root/environment` can hold [variables](https://github.com/AntinomyLabs/Emptiness#usage) for Emptiness, such as `DEEPSEEK_BASE_URL`, one `NAME=value` a line. They count from the next conversation you open.

## Development

To build the app you need a computer with Docker, Java 17 and the Android SDK (`ANDROID_HOME`):

```shell
git clone https://github.com/AntinomyLabs/Emptiness-Android
cd Emptiness-Android
./build.sh
adb install -r emptiness.apk
```

Android lets an app run only the programs it was installed with. [proot](https://github.com/termux/proot) is one of them, and starts the others: it shows them the folder of Debian as `/`. Opening files and starting programs take longer that way; computing, reading and writing do not.

| | |
|---|---|
| [`agent.sh`](agent.sh) | Gets and builds Emptiness |
| [`check.sh`](check.sh) | What the app relies on in it |
| [`parts.sh`](parts.sh) | Prepares Debian and proot |
| [`sign.sh`](sign.sh) | Signs the app for a release |
| [`Debian.kt`](app/src/main/java/com/antinomylabs/emptiness/Debian.kt) | Unpacks Debian, and starts programs in it |
| [`Projects.kt`](app/src/main/java/com/antinomylabs/emptiness/Projects.kt) | The projects and conversations on disk |
| [`Open.kt`](app/src/main/java/com/antinomylabs/emptiness/Open.kt) | A terminal that is open. [`Program.kt`](app/src/main/java/com/antinomylabs/emptiness/Program.kt) is a program that runs in one |
| [`Split.kt`](app/src/main/java/com/antinomylabs/emptiness/Split.kt) | The conversation and the command line, one above the other. [`Pane.kt`](app/src/main/java/com/antinomylabs/emptiness/Pane.kt) is one of the two |
| [`InputLine.kt`](app/src/main/java/com/antinomylabs/emptiness/InputLine.kt) | Makes the phone's field and the input line of Emptiness one. [`Field.kt`](app/src/main/java/com/antinomylabs/emptiness/Field.kt) gives it the same look |
| [`Shown.kt`](app/src/main/java/com/antinomylabs/emptiness/Shown.kt) | Finds lists, questions and addresses on the screen of a terminal |
| [`Taps.kt`](app/src/main/java/com/antinomylabs/emptiness/Taps.kt) | What a tap on one of those leads to: [`Reader.kt`](app/src/main/java/com/antinomylabs/emptiness/Reader.kt) shows a text, and [`PictureView.kt`](app/src/main/java/com/antinomylabs/emptiness/PictureView.kt) a picture |
| [`Answers.kt`](app/src/main/java/com/antinomylabs/emptiness/Answers.kt) | The answers to a question, as buttons |
| [`ScrollArea.kt`](app/src/main/java/com/antinomylabs/emptiness/ScrollArea.kt) | Scrolling: by pixels, with the phone's own gliding |
| [`Look.kt`](app/src/main/java/com/antinomylabs/emptiness/Look.kt) | Light or dark, and the colours of the terminal |
| [`TerminalPaint.kt`](app/src/main/java/com/antinomylabs/emptiness/TerminalPaint.kt) | Draws the letters of the terminal, real bold ones too. [`font.py`](font.py) makes the font |
| [`Popup.kt`](app/src/main/java/com/antinomylabs/emptiness/Popup.kt) | The menus |
| [`Updates.kt`](app/src/main/java/com/antinomylabs/emptiness/Updates.kt) | Asks GitHub for a newer version of the app |
| [`Notices.kt`](app/src/main/java/com/antinomylabs/emptiness/Notices.kt) | The notifications |
| [`Permissions.kt`](app/src/main/java/com/antinomylabs/emptiness/Permissions.kt) | What the person can allow, and how to ask for it |
| [`Awake.kt`](app/src/main/java/com/antinomylabs/emptiness/Awake.kt) | Keeps the phone awake for work. [`Clock.kt`](app/src/main/java/com/antinomylabs/emptiness/Clock.kt) notices when it has stopped the app |
| [`Phone.kt`](app/src/main/java/com/antinomylabs/emptiness/Phone.kt) | Answers the command `phone` |
| [`ProjectsProvider.kt`](app/src/main/java/com/antinomylabs/emptiness/ProjectsProvider.kt) | The projects in the Files app. [`Sharing.kt`](app/src/main/java/com/antinomylabs/emptiness/Sharing.kt) gives single files to other apps |
| [`SessionService.kt`](app/src/main/java/com/antinomylabs/emptiness/SessionService.kt) | Keeps them running in the background, and notifies |
| [`MainActivity.kt`](app/src/main/java/com/antinomylabs/emptiness/MainActivity.kt) | The screen; [`Sidebar.kt`](app/src/main/java/com/antinomylabs/emptiness/Sidebar.kt), [`ListMenu.kt`](app/src/main/java/com/antinomylabs/emptiness/ListMenu.kt), [`Side.kt`](app/src/main/java/com/antinomylabs/emptiness/Side.kt), [`KeyRow.kt`](app/src/main/java/com/antinomylabs/emptiness/KeyRow.kt), [`SendButton.kt`](app/src/main/java/com/antinomylabs/emptiness/SendButton.kt) and [`Attachments.kt`](app/src/main/java/com/antinomylabs/emptiness/Attachments.kt) are parts of it |
| [`assets`](app/src/main/assets) | What the model is told about the phone, the command `phone`, and a layout of fastfetch for a narrow screen. `xdg-open` has the phone open pages for programs in Debian, as for a sign-in |

Every build takes the newest Emptiness from GitHub, and the version of the app ends with its commit. To build another one, name where it is and its branch:

```shell
./build.sh ../Emptiness its-branch
```

The app reads what Emptiness shows on the screen. When something it relies on has changed there, the build stops and says what it is, and which file of the app has to follow.

An app you build is signed with the debug key of your computer. Android installs an update only if the key is the same, so it does not go over one from the releases, nor the other way round. [`sign.sh`](sign.sh) signs those for the releases, with a key that is kept.

## License

[MIT](LICENSE). The app also contains proot (GPL-2.0) with talloc (LGPL-3.0) and libandroid-shmem (BSD-3-Clause), the terminal of Termux (Apache-2.0), a font made of JetBrains Mono and Sarasa Fixed SC (OFL-1.1) and packages of Debian, each under its own license.
