# Changelog

## 0.3.0 (December 2026)

### New: two SIM cards
- **The ringing line** is shown on the call screen and in the call notification, with the name and color set in Android. Recents, the keypad and contact cards show it too. The colors can be turned off.
- **Filters for each line:** the unknown caller filter and the telemarketing filter can each be on for one SIM and off for the other.
- **Line for calls:** Android's setting, one of the SIMs, or ask each time. On the keypad, the line is shown under the star key: tap it to switch.
- **Line of a contact,** chosen on the card. It comes before every other setting.
- **Call back on the same line** (off by default), from Recents and from the filtered call notification.
- **Sync the line of contacts** (off by default, for address books synced with DAVx5): the choice is saved in the contact as work or home.
- **Voicemail numbers** are recognized on both lines.
- Emergency numbers never get a line nor a question: Android handles them.

These options only show up with at least two lines.

### New: contacts for your other apps
- Other apps can open Saki Phone to view, create, edit or choose a contact.

### Changed
- Lists scroll with a mouse wheel.

## 0.2.0 (December 2026)

### New
- **Themes:** Ink, Night, Amber and Paper (a light theme), chosen from tiles in OPTIONS, and shared with Saki Home if you want.
- **Address** on the contact card, with **Show on map** (opens your default maps app).
- **Birthday** on the contact card.
- **Website links** saved in a contact are shown with their networks, and recognised when possible (SoundCloud, Bluesky, Instagram...). Others are listed as WEB.
- **Edit address, website and birthday** directly in Saki Phone's contact editor.
- **Viber and Threema** join WhatsApp, Signal and Telegram in the messaging section (not tested on a real phone yet).
- **Discord and VRChat:** if you save the user ID instead of the username (a long number for Discord, `usr_...` for VRChat), Open goes straight to their profile. With a username, Saki Phone copies it and opens the app, ready to paste.
- **Decline telemarketing** (off by default): French telemarketing numbers and spoofed numbers go to voicemail, never your contacts. An unknown caller from a French telemarketing range shows LIKELY TELEMARKETING on the call screen and in Recents; a number that failed the carrier check shows SPOOFED NUMBER. See [TESTING.md](TESTING.md).
- **Long text scrolls slowly** (email addresses, addresses, names) instead of being cut off. On the contact list, only the highlighted row moves. Turned off when animations are off in Android settings.

### Changed
- At first launch, Saki Phone asks to become your default phone app, then to screen calls. Both are needed for the call screen and the filter.
- Phone numbers now say **MESSAGE** and **CALL**, like messaging apps.
- Tapping an email address opens your mail app. The Open button next to it is gone.
- A theme received from Saki Home is applied in the background, with no flicker when you come back.
