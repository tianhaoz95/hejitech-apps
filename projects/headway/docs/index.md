---
layout: home
hero:
  name: "Headway"
  text: "Your next Caltrain, at a glance"
  tagline: "Live Caltrain departures, delays and alerts on Even G2 glasses, steered with the R1 ring, and an iPhone that taps you when your train is late, cancelled, time to leave or a few minutes from your stop."
  image:
    src: /headway/icon.png
    alt: Headway
  actions:
    - theme: brand
      text: Open Headway
      link: https://headway.hejitech.workers.dev
    - theme: alt
      text: Download on the App Store
      link: https://apps.apple.com/app/headway-heads-up-transit/id6827422048
    - theme: alt
      text: Get it on Google Play
      link: https://play.google.com/store/apps/details?id=com.hejitech.headway
    - theme: alt
      text: Decisions
      link: /decisions
    - theme: alt
      text: Deployment
      link: /DEPLOY

features:
  - title: Your commute by default
    details: Save a morning and an evening pair of stations. Before your switch time the glasses open on the morning trains, after it on the evening ones. No taps on the platform.
  - title: Made for the ring
    details: Swipe through the next trains, tap to flip direction, hold for the menu (track the train you're on, any two stations, alerts), double-tap to exit. One glance.
  - title: Alerts that matter
    details: Delays past your threshold, cancellations, Caltrain's service alerts for your stations, a leave-now reminder for your usual train, and a heads-up before your stop.
---

## Get Headway

- **iPhone + Apple Watch:** [Headway: Heads-Up Transit on the App Store](https://apps.apple.com/app/headway-heads-up-transit/id6827422048) (free, with Headway Pro inside).
- **Android + Wear OS:** [Headway: Caltrain Alerts on Google Play](https://play.google.com/store/apps/details?id=com.hejitech.headway) (free, with Headway Pro inside).
- **Even G2 glasses:** the Headway plugin in the Even Hub, in the Even app; pair it with a code from the phone app (Settings › Even G2 Glasses).
- **Web:** [headway.hejitech.workers.dev](https://headway.hejitech.workers.dev) for the live board and your commute settings.

Scan with your phone's camera:

<div class="store-qr">
  <a href="https://apps.apple.com/app/headway-heads-up-transit/id6827422048"><img src="/headway/qr-app-store.svg" width="160" height="160" alt="QR code for Headway on the App Store" /><span>App Store · iPhone + Apple Watch</span></a>
  <a href="https://play.google.com/store/apps/details?id=com.hejitech.headway"><img src="/headway/qr-google-play.svg" width="160" height="160" alt="QR code for Headway on Google Play" /><span>Google Play · Android + Wear OS</span></a>
</div>

<style>
.store-qr { display: flex; flex-wrap: wrap; gap: 24px; margin: 16px 0 8px; }
.store-qr a { display: flex; flex-direction: column; align-items: center; gap: 8px; text-decoration: none; font-size: 14px; }
.store-qr img { background: #fff; padding: 8px; border-radius: 8px; border: 1px solid var(--vp-c-divider); }
</style>

## See it in 30 seconds

<div class="promo-video">
  <iframe src="https://www.youtube-nocookie.com/embed/86bB9Q3GgK4?rel=0" title="Headway: your next Caltrain, at a glance (30 s)" loading="lazy" allow="encrypted-media; picture-in-picture; fullscreen" allowfullscreen referrerpolicy="strict-origin-when-cross-origin"></iframe>
</div>

Everyone in the city runs for the train; Lin's next Caltrain is in her glasses, and her phone taps
her when it's time to go. Train times and alerts in the video are demo data; people and scenes are
AI-generated. [Watch on YouTube](https://youtu.be/86bB9Q3GgK4).

## How it fits together

```
511.org GTFS-Realtime (Caltrain) ──every 2 min──▶ Headway Worker (cron + snapshot)
Caltrain timetable (compiled into @headway/core) ─┘   ├─ /api/me/board ─▶ Even G2 plugin (R1 gestures)
                                                      ├─ /api/*        ─▶ iPhone app, web settings
                                                      ├─ alert engine  ─▶ APNs ─▶ iPhone (→ glasses via the Even app)
                                                      └─ /mcp          ─▶ your assistant ("when's my next train?")
```

- **One engine.** `@headway/core` holds the compiled timetable, the GTFS-Realtime reader, boards,
  the alert rules and the glasses' screens with the R1 state machine. The Worker, the plugin (offline
  too), the web preview and the tests all use it.
- **Live when it can be.** The Worker fetches Caltrain's trip updates from 511.org every two minutes
  (its token allows 60 requests an hour) and service alerts every ten; boards show `SCHED` when the
  snapshot is older than ten minutes, and the glasses fall back to the bundled timetable offline.
- **Sign in once on the phone.** Google or Apple on the shared HEJI account; the glasses pair with a
  six-digit code and never sign in themselves.
