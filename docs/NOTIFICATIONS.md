# Locked-phone alerts: setup and troubleshooting

iPhones pause web pages when they are locked, so Lullo's own chime can't reach a locked iPhone. Locked-phone alerts fill that gap: when crying starts, the **nursery** sends a short notification ("Crying in the nursery") through **ntfy**, a free notification service, to an app on your phone.

Lullo is not a medical device and does not monitor breathing. Notifications are best effort: Lullo can tell you the nursery handed an alert to ntfy, **not** that it reached your phone. Keep another way of hearing your baby.

## Set up (once per phone)

1. Install **ntfy** from the App Store or Google Play. Allow it to send notifications. On iPhone, allow **Time Sensitive** notifications for ntfy if offered, so Focus modes don't hold them back.
2. In Lullo on your phone: **Settings › Locked-phone alerts**, turn it **on**. A private topic appears (`lullo-` and 26 random characters).
3. Tap **Copy topic**. In ntfy, tap **+**, paste the topic, keep the server as `ntfy.sh`, and subscribe.
4. Back in Lullo, tap **Send a test**. The test goes from the **nursery** to ntfy, the same way a real alert does. It should appear in ntfy within a few seconds.
5. Lock your phone and try a real alert with a crying sound played near the nursery (see `docs/MANUAL_DEVICE_TESTING.md`, test 5).

## What the status line means

| You see | Meaning |
|---|---|
| Off. Turn on to get a notification… | Locked-phone alerts are disabled on this phone. |
| Set up on this phone. The nursery confirms… | The topic is saved on this phone, but the nursery hasn't confirmed it yet (the phone isn't connected right now). |
| Set up: the nursery sends crying alerts to this topic. No alert sent yet. | The nursery has the topic. Nothing has been sent since it last started. |
| Test handed to ntfy at 10:42 / Last alert handed to ntfy at 02:13. Lullo can't confirm delivery… | ntfy accepted it. Check the ntfy app to see whether it actually arrived. |
| The last alert at 02:13 didn't reach ntfy, even after a retry. Keep this phone unlocked… | The nursery couldn't reach ntfy (internet down, ntfy down). It retried once after 15 seconds. Alerts are not working right now. |

Each phone sees only its own alert status, never another phone's.

## Who gets alerts

- When crying starts, the alert goes to the phone **on duty** (Settings › On duty) if it has locked-phone alerts on; otherwise to every phone that has them on.
- If crying lasts **3 minutes**, every phone with locked-phone alerts gets "Still crying after 3 minutes".
- At most one crying alert a minute (the 3-minute escalation is separate). Test alerts: one per 30 seconds per phone.
- Viewers can't turn on locked-phone alerts or send tests.

## Keeping the topic private

- Anyone who knows your topic can read your alerts on ntfy.sh. The topic is random (about 129 bits), never sent to other phones, and never shown in Lullo except on your own Settings screen.
- If you think someone else has it, tap **New topic** and subscribe to the new one in ntfy. The nursery stops sending to the old one at once.
- Removing a phone from the nursery deletes its topic there.

## Troubleshooting

| Problem | Try |
|---|---|
| The test never arrives | Check the topic in ntfy matches exactly (Copy topic, paste again). Check ntfy's notification permission in the phone's Settings. Check the server is `https://ntfy.sh`. |
| Status says the test was handed to ntfy, but nothing arrived | ntfy accepted it, so the problem is between ntfy and your phone: notification permission, Focus/Do Not Disturb, Low Power Mode, or a poor connection. Open the ntfy app to see whether the message is listed there. |
| "didn't reach ntfy" | The nursery has no internet, or ntfy.sh is down. Check the nursery device's Wi-Fi. |
| "Connect to the nursery first" | The test goes through the nursery, so this phone must be connected. |
| Alerts arrive late | ntfy and Apple/Google push delivery can delay messages, especially in Low Power Mode. Note the delay in manual test 5.4. |
| I paired again from the Home Screen app | A Home Screen app on iPhone has its own storage, so it gets a new topic. Subscribe to the new topic in ntfy. |

## Limits and what could replace ntfy later

See `docs/INFRASTRUCTURE_OPTIONS.md` (Notification options): authenticated or self-hosted ntfy, Web Push for Home Screen apps, and native iOS/Android apps with Apple and Google push. None is deployed; each needs the owner's approval and some need paid accounts.
