# Aizen: a desktop mascot assistant for Windows

[Português](README.md) | **English**

A Shimeji that lives on your desktop and works for you: it announces your e-mails, obeys voice commands (in Brazilian Portuguese), shows the screens of your other computers and follows the deployments of your [Coolify](https://coolify.io) server.

![The mascot holding a letter, on the phone, on a laptop, checking the time, training with a sword and drinking tea](docs/imagens/aizen.gif)

> The mascot speaks **Brazilian Portuguese**: menus, speech bubbles, voice commands and the web panel. Most of the documentation is in Portuguese too.

## What it does

**The Windows program alone**

- Walks, climbs windows, sits, naps, and can be dragged and thrown.
- Announces e-mails (IMAP or classic Outlook), meetings, WhatsApp, Nextcloud, the weather and messages from your own programs.
- Takes spoken or typed requests: reminders, focus mode, agenda, opening programs and sites. Speech is recognized offline.
- Tells you when Claude Code finishes, and asks for its permissions in a speech bubble.
- Asks for a password after some time idle.

**With your own server (optional)**

- Messages, files and commands between your computers.
- Remote desktop, from another mascot or from any browser, phones included.
- A web panel with two-factor authentication.
- Coolify build announcements, Wake-on-LAN and an Alexa skill.

## Install on Windows

You need 64-bit Windows 10 or 11 and **JDK 21 or newer** ([Eclipse Temurin](https://adoptium.net/) works).

1. `git clone https://github.com/duirron/shimeji-assistant.git`, or download the ZIP.
2. Double-click `Shimeji-ee.bat`. It builds, installs to `%LOCALAPPDATA%\Shimeji-ee` and creates the shortcuts.
3. Open the `Shimeji-ee.exe` that it shows. From then on it starts with Windows.

Right-click the mascot to find almost everything.

## Install the server on Coolify

1. **+ New > Public Repository**, with this repository's URL.
2. Build strategy **Docker Compose**, base directory `/integrations/hub`, compose file `/docker-compose.yml`.
3. Add an HTTPS domain to the **hub** service, port `3000`, and deploy.
4. The hub's log shows two generated passwords: one for the mascots (`Password of your Aizens`) and one for the web panel (`Password of the panel`). To choose them, set `SENHA` and `PAINEL_SENHA`.
5. Check that `https://your-domain/health` answers `"ok":true`.
6. Open `https://your-domain/painel` right away and set up two-factor authentication.
7. Right-click the mascot > **Conectar ao servidor...** and type the address, a name for the computer, the first password and the code of your authenticator app. Without the code, leave it empty and approve the computer in the panel.

Every variable is optional and described in [.env.example](integrations/hub/.env.example). The [full guide](docs/instalar-no-coolify.md) is in Portuguese.

## Privacy

No telemetry, no account, no server of ours. Computers only make outgoing connections, to the server that you run. Remote access is off until you turn it on. See [SECURITY.md](SECURITY.md).

## Credits and license

Based on [Shimeji-ee](https://github.com/dinosu/shimeji-ee) ([New BSD](LICENSE)) and on the original Shimeji by Yuki Yamada, Group Finity ([zlib/libpng](originallicense.txt)). Libraries are listed in [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt).

**About the character:** this is a non-profit fan project, not affiliated with the owners of *Bleach*. Sosuke Aizen was created by Tite Kubo. The drawings are fan art by Kyuna, plus new AI-made poses based on them. The code license does **not** cover the images in `img/Aizen` and `arte`. Replace the character for any commercial use.
