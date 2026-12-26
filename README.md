# Saki Phone

**A calm phone app, for people the phone wears out.**

![Saki Phone](social-preview.png)

An unknown number rings at the worst moment. A telemarketer, again. Or maybe the doctor.

Saki Phone replaces your phone app with something quieter. It can screen unknown callers without letting the phone ring, keeps a visible trace of every call it held back, and lets you answer with a text instead of picking up. Nothing is lost, nothing barges in.

It has no internet access. Your contacts and call history stay on your phone.

## What it stands for

Saki Phone gives you what you came for, then lets you go.

A dumbphone takes features away. Saki Phone keeps them and puts you in control: you keep the phone you have, and it becomes calm, discreet and predictable.

- **Nothing on the way asks for your attention.** You're told what happened, quietly, and you decide what to do with it.
- **The shortest path to what you already know you want.** Start typing a name or a number, the right contact is already there.
- **Caution over zeal.** The filter never makes a call vanish: every screened call is listed, and calling back takes one tap.
- **What you do a hundred times a day is instant.** No animation between tabs, contacts or the keypad.
- **You change things where you see them.** Edit a contact on its card, not in a hidden menu.
- **Honest by design.** What hasn't been tested is written down, and the code is open to read.

## Why Saki Phone

- **Unknown callers, filtered.** Straight to voicemail, without ringing, and every filtered call stays visible in Recents.
- **Two SIM cards, set the way you want.** See at a glance which one is ringing, and decide for each what gets through. [More below](#two-sim-cards).
- **Telemarketing, declined.** French telemarketing ranges and numbers that failed the carrier check go to voicemail. Your contacts never do. Off until you turn it on.
- **Decline with a message.** "Can't talk right now, I'll call you back", sent in one tap.
- **Contacts, managed here.** Numbers, messaging apps, socials (Discord, VRChat, Bluesky, Instagram and more), address with a map link, birthday. All editable in place.
- **Four themes.** Ink, Night, Amber and Paper, shared with Saki Home if you want.
- **Nothing leaves your phone.** There is no `INTERNET` permission in the app. You can check.

## Two SIM cards

One phone, two numbers: home and work, or two countries. With two SIM cards (or eSIMs), a SIM CARDS section shows up in OPTIONS. With a single SIM, you never see any of this.

- **Which line is ringing.** The call screen shows its name in the color you gave that SIM in Android. Recents, the keypad and contact cards carry the same small mark.
- **Filters, line by line.** Screen unknown callers on your home line and let every call through on the work line, or the other way round. The telemarketing filter has its own choice for each line.
- **Which line you call from.** Android's setting, always the same SIM, or ask each time. You can still switch on the keypad before calling.
- **A line for each contact.** Set it once on the contact's card, it always comes first.
- **Call back on the same line.** If you want: a call received on the work line is returned from the work line.
- **Contacts synced with DAVx5?** The line chosen for a contact can be saved in the contact itself, so it follows your address book. Off until you turn it on.

Emergency numbers skip all of it: no question, Android picks the line.

![Two SIM cards in Saki Phone: options, incoming call, recents and contact card](two-sims.png)

## What's inside

- Contacts with an A to Z wheel and favorites
- Keypad that suggests contacts as you type, whatever the number format
- Recents grouped by person, missed calls in color, block or remove a number
- Full call screen: speaker, mute, keypad, hold, second call, conference
- Opens contacts for your other apps: view, create, edit or choose one
- Screen off when the phone is at your ear
- Long text (emails, addresses) scrolls slowly instead of being cut off
- Screen reader labels and support for the system font size
- English, French, German, Spanish, Dutch, Italian and Japanese

![Saki Phone: contacts, recents, keypad and incoming call](screenshots.png)

## Install

1. Download `saki-phone-0.3.0.apk` from [Releases](../../releases).
2. Install it, open Saki Phone and accept it as your **default phone app**.
3. Contacts and notifications are asked for when needed.

Signing certificate SHA-256:
`6ea1e915c5d7b01ecab4389642f23a02b63305b9f9546324a58d2cc7fd7e45f9`

Requires Android 14 or later.

Pairs with [Saki Home](https://github.com/sakie-me/saki-home): your contacts show up in its search and open here.

## Good to know

Saki Phone is in beta, and some features can't be tried on a single test phone. **The unknown caller filter is off until you turn it on.** If you can't afford to miss a call, read [TESTING.md](TESTING.md) first: it lists what has been checked in real conditions and what hasn't yet.

Every permission and why it's there: [PERMISSIONS.md](PERMISSIONS.md). Why things work the way they do: [WHY.md](WHY.md). What's new: [CHANGELOG.md](CHANGELOG.md).

Found a bug, or a translation that sounds off? Open an [issue](../../issues).

## License

The code is free software: [GPL 3](LICENSE), with three extra terms written in [NOTICE](NOTICE). In short: keep the credits, and if you change the app or build on its code, give it another name. The names, Japanese characters and logos are mine, see [TRADEMARKS.md](TRADEMARKS.md).

Made by **SAKIΞ** · [sakie.me](https://sakie.me). Code written with Claude (Anthropic) as collaborator.
