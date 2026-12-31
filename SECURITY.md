# Security Policy

## Supported versions

Security fixes go into the latest 1.1.x release. There are no backports for older versions, so please update before reporting a problem.

| Version | Supported          |
| ------- | ------------------ |
| 1.1.x   | :white_check_mark: |
| < 1.1   | :x:                |

## Reporting a vulnerability

Don't open a public issue for a security problem. Use GitHub's private vulnerability reporting:

1. Sign in to GitHub and open the [Security tab](https://github.com/youyouyo006-source/soulssmp/security).
2. Click **Report a vulnerability**.
3. Fill in the advisory draft with the details below. Only you and the maintainer can see it.

GitHub only offers the **Report a vulnerability** button on public repositories with private vulnerability reporting enabled. If the button isn't there, open a normal issue that says you have a security report, without any exploit details, and we'll sort out a private channel.

### What to include

- SOULS version, Paper version and Java version.
- Whether PlaceholderAPI or Skript is installed, and which versions.
- Steps to reproduce, or a small proof of concept. Logs and config snippets help too, but remove tokens, IP addresses and other server secrets first.
- What an attacker can do with the issue, and what access they need to start (for example, a normal player account or console access).

### What to expect

This is a small project maintained in spare time, so replies are best effort. I aim to acknowledge a report within 3 working days and give an initial assessment within 7.

- **If the report is accepted:** I'll confirm the affected versions, work on a fix and release it as a patch version. A GitHub security advisory will follow once users have had a reasonable chance to update. You'll be credited unless you'd rather not be.
- **If the report is declined:** I'll explain why. If the problem belongs in Paper, PlaceholderAPI, Skript or the server setup, I'll point you to the right project.

Please keep the details private until a fix has been released.

## Scope

In scope: the SOULS jar and source, including Soul balances and elimination state, the persistent data files, command and permission checks, weapon abilities, Soul Shard withdrawals and redemption, the built-in resource pack HTTP server, the scoreboard, leaderboard GUI, and the optional PlaceholderAPI and Skript hooks.

Out of scope: bugs in Paper, PlaceholderAPI or Skript themselves, and issues that require operator permissions or direct access to the server files unless they cross a permission boundary.
