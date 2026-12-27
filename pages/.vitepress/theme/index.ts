import DefaultTheme from "vitepress/theme";
import type { Theme } from "vitepress";
import { h } from "vue";
import HeroDock from "./HeroDock.vue";
import HeroSearch from "./HeroSearch.vue";
import NotFound from "./NotFound.vue";
import "./custom.css";

/** The deployed commit (pages.yml builds with GITHUB_SHA), for FeedbackKit's fix verification. */
declare const __PAGES_BUILD__: string;

/**
 * FeedbackKit on every page: an app's docs send feedback to that app's FeedbackKit project; the
 * rest of the site (home, monorepo guide, apps without their own project) to "HEJI Apps".
 */
const FEEDBACK: Record<string, { projectKey: string; color: string }> = {
  waypack: { projectKey: "pk_c5ee250130193ffbecb8ae805ae527a2290b", color: "#1D6FE0" },
  weehours: { projectKey: "pk_604687441a09f75c25677351ae4829367812", color: "#6d5bd0" },
  voxbrief: { projectKey: "pk_ce5190382c4088fadd519900c439fa77ddf9", color: "#1D4ED8" },
  meowtrix: { projectKey: "pk_4d50e0ce37d5530bfeb35210dd8af1b782be", color: "#7c3aed" },
};
const SITE = { projectKey: "pk_cfbd00c5689d5b269994583117ae708bcc08", color: "#2f5bea" };
const ENDPOINT = "https://feedback-kit.hejitech.workers.dev/functions/v1/ingest-feedback";

export default {
  extends: DefaultTheme,
  // The home hero gets a search field and the app dock under its tagline; missing pages get NotFound.
  Layout: () =>
    h(DefaultTheme.Layout, null, {
      "home-hero-actions-after": () => [h(HeroSearch), h(HeroDock)],
      "not-found": () => h(NotFound),
    }),
  enhanceApp({ router }) {
    if (typeof window === "undefined") return;
    let current = "";
    const route = async (path: string) => {
      const segment = path.replace(/^\/hejitech-apps\//, "/").split("/")[1] ?? "";
      const section = segment in FEEDBACK ? segment : "site";
      const cfg = FEEDBACK[section] ?? SITE;
      const { FeedbackKit } = await import("feedbackkit-web");
      if (current !== section) {
        FeedbackKit.configure({ projectKey: cfg.projectKey, endpoint: ENDPOINT, appVersion: "docs", appBuild: __PAGES_BUILD__ });
        FeedbackKit.theme = { primaryColorHex: cfg.color };
        if (!current) {
          FeedbackKit.showFloatingTriggerButton();
          FeedbackKit.enableKeyboardShortcut();
          FeedbackKit.enableFixVerification();
        }
        current = section;
      }
      FeedbackKit.currentScreen = `Docs - ${path.replace(/^\/hejitech-apps/, "") || "/"}`;
    };
    void route(window.location.pathname);
    const previous = router.onAfterRouteChange;
    router.onAfterRouteChange = (to) => {
      previous?.(to);
      void route(to);
    };
  },
} satisfies Theme;
