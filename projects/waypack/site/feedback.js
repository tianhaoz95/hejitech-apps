(function () {
  function initFeedbackKit() {
    if (typeof window === "undefined" || !window.FeedbackKit) return;

    FeedbackKit.configure({
      projectKey: "pk_c5ee250130193ffbecb8ae805ae527a2290b",
      endpoint: "https://feedback-kit.hejitech.workers.dev/functions/v1/ingest-feedback",
      appVersion: "1.0.1",
    });

    FeedbackKit.theme = {
      primaryColorHex: "#B4523A",
    };

    var path = window.location.pathname;
    if (path === "/" || path === "/index.html" || path === "") {
      FeedbackKit.currentScreen = "Landing";
    } else if (path.startsWith("/account")) {
      FeedbackKit.currentScreen = "Account";
    } else if (path.startsWith("/join")) {
      FeedbackKit.currentScreen = "Join";
    } else if (path.startsWith("/remix")) {
      FeedbackKit.currentScreen = "Remix";
    } else if (path.startsWith("/discover")) {
      FeedbackKit.currentScreen = "Discover";
    } else if (path.startsWith("/trips/")) {
      FeedbackKit.currentScreen = "Template";
    } else if (path.startsWith("/privacy")) {
      FeedbackKit.currentScreen = "Privacy";
    } else if (path.startsWith("/terms")) {
      FeedbackKit.currentScreen = "Terms";
    } else {
      FeedbackKit.currentScreen = path;
    }

    // Framed pages (the account portal's Discover tab loads /discover?embed=1) would draw a
    // second button over the host page's own.
    if (window.parent === window) FeedbackKit.showFloatingTriggerButton();
    FeedbackKit.enableFixVerification();
  }

  if (window.FeedbackKit) {
    initFeedbackKit();
  } else if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initFeedbackKit);
  } else {
    initFeedbackKit();
  }
})();
