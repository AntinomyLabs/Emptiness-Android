#!/bin/sh
# The app reads what Emptiness shows, and what it keeps on disk. This looks in the source of an Emptiness for all that the
# app relies on, and says which file of the app has to change when something is different there.
set -eu

# Without the tests, which may go on saying what is no longer so.
code=$(find "$1/crates" -path '*/src/*' -name '*.rs' ! -name tests.rs \
    -exec awk 'FNR == 1 { test = 0 } /^mod tests \{/ { test = 1 } !test' {} +)
fails=0

# A file of the app, and a text that has to be in the source.
relies() {
    printf '%s\n' "$code" | grep -F -- "$2" > /dev/null && return
    echo "$1 relies on this, which Emptiness no longer has: $2" >&2
    fails=1
}

relies InputLine.kt 'PROMPT: &str = "› "'
relies InputLine.kt '"Describe a task '
relies InputLine.kt '"Add a message '
relies InputLine.kt '"Paste it here, then press enter"' # it asks for a key
relies InputLine.kt '"Waiting for your browser, or ' # it has opened a page to sign in
relies InputLine.kt '"   (TAB)"' # the key that takes its guess
relies Open.kt 'images::dropped(text)' # a path that is pasted becomes a picture
relies Open.kt "(_, Some(_)) => '●'" # the title while it works
relies Open.kt "(Some(_), _) => '?'"
relies Open.kt '.state/lock'
relies Open.kt 'EnableFocusChange' # it wants to know whether somebody looks
relies Open.kt '?25l' # no cursor while it draws
relies Shown.kt 'format!("↑↓ move ' # the row below a list
relies Shown.kt 'format!("■ {}", question.title' # the first row of a question
relies Shown.kt 'BAR: &str = "▎"' # beside a message
relies Shown.kt 'format!("({number:02})")' # alone in its first row
relies Shown.kt 'color_prompt(&mut input, if self.focused { Ink::Lotus }' # where the keys go to the talk on the side
relies Shown.kt '" (ESC) CLOSE "' # rows that name a key
relies Shown.kt '"(↑) EDIT"'
relies Shown.kt 'Line::of(format!("  {}", group.to_uppercase()), Ink::Azure)' # a heading in a list
relies Shown.kt 'format!("({}) {label}", key.to_ascii_uppercase())' # an answer, and the key for it
relies MainActivity.kt 'self.agent.cancel.cancel()' # Esc stops the work
relies Projects.kt 'join("sessions")'
relies Projects.kt 'join("trace")'
relies Projects.kt '"transcript.json"'
relies Projects.kt 'if i == 0 { b"\n" } else { b",\n" }' # a line for each message
relies Projects.kt '.state/meta.json'
relies Projects.kt 'join("auth.json")'
relies SessionService.kt 'write_all(b"\x07")' # it rings when it is done
relies MainActivity.kt '"/login" => log_in(ui, host, rest)' # a provider can follow the command
relies Debian.kt '"EMPTINESS_THEME"'
relies Debian.kt '"EMPTINESS_MOTION"'
relies Debian.kt '"/usr/bin/xdg-open"' # what opens a page, and whether it tries
relies Debian.kt '["DISPLAY", "WAYLAND_DISPLAY"].iter().any(|v| var_os(v).is_some())'
relies Debian.kt 'files.git'
relies Look.kt '"COLORTERM"'

# The dark theme: greys, and the numbers of the other colours.
relies Look.kt 'paper: (0x08, 0x09, 0x0a)'
relies Look.kt 'ink: (0xeb, 0xec, 0xec)'
relies Look.kt 'mute: (0xb6, 0xba, 0xbd)'
relies Look.kt 'dim: (0x8d, 0x92, 0x96)'
relies Look.kt 'rule: (0x3c, 0x3e, 0x41)'
relies Look.kt 'block: 32'
for color in 'azure: 111' 'ochre: 215' 'jade: 79' 'lotus: 183' 'added: 114' 'removed: 210' 'added_ground: 22' \
    'removed_ground: 52' 'caution: 221' 'danger: 203'; do
    printf '%s\n' "$code" | grep -E " ${color%: *}: \(\(.*\), ${color#*: }\)" > /dev/null || relies Look.kt "$color"
done

exit $fails
