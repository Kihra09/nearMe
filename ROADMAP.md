# nearMe roadmap (Tempo plans, Kihra tracks)

Rules for every update
1. One zip = the full project (cumulative). A failed push/build never loses features.
2. Glitch fixes anything in logs/last-build-errors.txt first.
3. Vex ships the next feature below. Pixel writes the playtest list. Rigger ships kweb.zip + push command.

| # | Headline feature | Bonus | Status |
|---|------------------|-------|--------|
| 10 | Settings tab (notifications, vibrate, autostart, nickname, reset, about) | delete-all-chats, scrollable tabs | DONE |
| 11 | Message reactions (double-tap = heart, long-press = picker, synced) | DB migration kept; NSO/POLLYGRID window skin + taskbar + task-manager stats; handshake retry; old-build detection | DONE |
| 12 | Internet relay (MQTT, end-to-end encrypted) + demo friend bot + loopback diagnostics | relay URL setting, reachability self-test | DONE |
| 13 | Reply-to / quote a message | jump to quoted message | next |
| 14 | Delete for me / delete for everyone | undo bar | |
| 15 | Images (compressed, thumbnail + full on tap) | save to gallery | |
| 16 | Voice notes (hold to record) | waveform + playback speed | |
| 17 | Nearby Room: open local channel for everyone in range | name + color per person | |
| 18 | Relay mode: friends' phones carry messages for you (multi-hop) | hop counter, TTL | |
| 19 | Disappearing messages timer per chat | | |
| 20 | App lock (PIN / biometric) | hide previews | |
| 21 | Encrypted backup / restore of chats | | |
| 22 | Theme studio 2: Needy-Streamer-style presets, apply to Messages tab | wallpaper in TikTok chat | |
| 23 | Streak extras: freeze, milestones, streak leaderboard of friends | celebration animation | |
| 24 | Onboarding + permission wizard + radio self-heal | | |
| 25 | Status / "now playing" notes shown to friends in range | | |
| 26 | Polish pass: animations, empty states, accessibility, tablet layout | | |

## Update 18 (done)
Archive chats, mute 1h/8h/always, jump to quoted message, smooth message animation, text size,
crash log shown after restart, welcome screen, share my code, export all chats, notification grouping.

## Skipped for now (needs more than free/untested code)
Profile photos, group chats, voice notes, video, polls, disappearing messages, link previews,
reply-from-notification, dark mode, per-chat wallpaper, app lock (you asked to skip), automated tests.

## Update 19 (done, by batch)
1 Stuck-message reasons + Resend + "Not sent" state. 2 Safety number screen + friend build.
3 Declutter: Radio advanced tools, collapsible Settings, Read-all only when unread.
4 Per-chat wallpaper (colour or photo).
