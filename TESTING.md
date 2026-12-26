# What has been tested

Saki Phone is used every day on a Pixel 8 (Android 17, Belgian carriers, a second SIM since December 2026) and checked on emulators (Android 14 small screen, Android 16 large screen). Calling, answering, the call screen, contacts, favourites, blocked numbers and the call history work in daily use.

Some features can't be tried on that phone: they need a French number, a carrier that signs calls, or two real calls at once. They're listed below. They are not guesswork: each one is built on a documented Android feature or an official source, linked next to it, and Saki Phone only passes along what Android or the carrier reports. Still, real phones and carriers sometimes behave differently from the documentation. If you try one of them, please tell us how it went in an [issue](../../issues).

No code was copied from other projects. The links below are the documentation and the official texts that the code follows.

## Not tested in real conditions

**Unknown caller filter**
Checked on an emulator, and seen working on a real call. Calls from numbers that aren't in your contacts (and that you haven't called in the last 30 days) are declined and sent to voicemail, with a FILTERED line in Recents and a silent notification. Off until you turn it on.
Built on Android's call screening: [CallScreeningService](https://developer.android.com/reference/android/telecom/CallScreeningService).

**Decline telemarketing**
Checked on an emulator with simulated French numbers. Off until you turn it on. Your contacts are never declined.
- French telemarketing ranges: since 1 January 2023, automated calling platforms in France may only call from 01 62, 01 63, 02 70, 02 71, 03 77, 03 78, 04 24, 04 25, 05 68, 05 69, 09 48 and 09 49 (plus 09 475 to 09 479 overseas). Source: [ARCEP decision no. 2022-1583](https://www.arcep.fr/uploads/tx_gsavis/22-1583.pdf), section 2.3.7. These numbers are also used by appointment and delivery robots, so Saki Phone says "likely telemarketing", not "telemarketing". Numbers from other countries are never flagged.
- Spoofed numbers: **not tested at all**, an emulator can't fake a carrier check. When the carrier verifies the caller ID (STIR/SHAKEN) and the check fails, Android reports it and Saki Phone shows SPOOFED NUMBER. Many carriers never send this result, so on most networks nothing will ever show. Source: [Call.Details.getCallerNumberVerificationStatus](https://developer.android.com/reference/android/telecom/Call.Details#getCallerNumberVerificationStatus()).

**Decline with a message**
Not yet confirmed on a real call. The message is sent by Android itself, not by Saki Phone: [Call.reject](https://developer.android.com/reference/android/telecom/Call#reject(boolean,%20java.lang.String)).

**Two calls at once**
Switching and merging between two real calls, and answering a second call during a call, have not been tried yet. Merging only appears when the carrier allows it. Source: [Call.mergeConference](https://developer.android.com/reference/android/telecom/Call#mergeConference()), [Call.swapConference](https://developer.android.com/reference/android/telecom/Call#swapConference()).

**Two lines (two SIM cards, or a SIM and an eSIM)**
In use on a Pixel 8 with a SIM and an eSIM. Real calls went out on both lines, and a real unknown caller was declined on the line that has the filter. Names and colors come from Android's settings on that phone.

Checked on an emulator only: ask each time, call back on the same line, the telemarketing filter for each line, and emergency numbers.
- Android doesn't tell the filter which line is ringing, so Saki Phone looks for the SIM that rings at that moment. If it can't tell and the filter is off for one of the lines, the call rings: better one call too many than one missed.
- When Android itself asks which line to use, Saki Phone shows each line with its name. Source: [Call.AVAILABLE_PHONE_ACCOUNTS](https://developer.android.com/reference/android/telecom/Call#AVAILABLE_PHONE_ACCOUNTS).
- The voicemail number of the second line, and three lines or more: not tested.

**Line of contacts synced with DAVx5**
Saved in the contact as `X-SAKI-LINE:work` or `X-SAKI-LINE:home`. Tried with one address book server (Radicale). Other servers should keep the property, but some may drop it.

**Missed call notification**
Not yet confirmed on a real missed call. Tapping it should open Recents. Built on Android's [InCallService](https://developer.android.com/reference/android/telecom/InCallService), used by every default phone app.

**Viber and Threema**
Not tried on a real phone. Saki Phone finds them through the entries these apps add to your Android contacts, like it does for WhatsApp, Signal and Telegram (which are tested). If the app stores them differently, the button just doesn't appear.

## Translations

German, Spanish, Dutch, Italian and Japanese are machine translations, checked with DeepL but not yet reviewed by native speakers. Corrections are welcome.
