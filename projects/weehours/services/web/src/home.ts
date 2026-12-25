// The landing page doubles as the app: with a session in this browser, or opened from the Home
// Screen, the inline script in index.html sets `app-mode` before anything draws, and the log loads
// into #app. Without a session it falls back to the landing page (log.ts), except on the Home Screen,
// where it shows sign-in.
if (document.documentElement.classList.contains("app-mode")) void import("./log.ts");
