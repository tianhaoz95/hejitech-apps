# Folio: App Store Connect › App Privacy answers

From the iPhone app's code (2026-12-21). Folio has no third-party SDKs: no analytics, crash reporting,
ads or tracking. The App Store Connect API can't fill this in, so it's done on the website (App Privacy › Get Started, then Publish).

- **Do you or your third-party partners collect data from this app?** Yes.
- **Tracking:** No for every data type. Nothing is used for ads or shared with data brokers.
- **Purpose:** App Functionality for each type (also Account Management where the form offers it
  for email and user ID).
- **Linked to the user:** Yes for each type (everything belongs to the account).

| App Privacy type | Why |
| --- | --- |
| Contact Info › Email Address | the account (Sign in with Apple / Google, review email sign-in) |
| Identifiers › User ID | the account; owner and members of each artifact |
| User Content › Other User Content | artifacts, suggestions, comments, tags, favorites, sharing |
| User Content › Photos or Videos | photos shared into Folio from the share sheet become an artifact |
| Purchases › Purchase History | App Store transactions are sent to Folio's server to unlock Pro on every platform |
| Usage Data › Product Interaction | monthly request counts per account for the free-plan limits |

Not collected: location, contacts, health, financial info, browsing/search history, diagnostics,
device ID. The APNs push token is a delivery address, not an advertising or device identifier.

Privacy policy: https://folio.hejitech.workers.dev/privacy/
