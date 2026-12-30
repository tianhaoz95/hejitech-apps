// Every page: header state (signed in, admin link) and sign-out.
import { api, currentSession, supabase } from "./supabase.ts";

const ADMIN_CACHE_KEY = "g2digest.is_admin";
let checkedToken: string | null = null;

function setAdminVisible(show: boolean) {
  document.querySelectorAll<HTMLElement>("[data-admin]").forEach((n) => (n.hidden = !show));
}

function readCachedAdmin(userId: string): boolean {
  try {
    return sessionStorage.getItem(ADMIN_CACHE_KEY) === userId;
  } catch {
    return false;
  }
}

function writeCachedAdmin(userId: string | null) {
  try {
    if (userId) sessionStorage.setItem(ADMIN_CACHE_KEY, userId);
    else sessionStorage.removeItem(ADMIN_CACHE_KEY);
  } catch {
    /* ignore */
  }
}

async function header() {
  const s = await currentSession();
  document.querySelectorAll<HTMLElement>("[data-signed-in]").forEach((n) => (n.hidden = !s));
  document.querySelectorAll<HTMLElement>("[data-signed-out]").forEach((n) => (n.hidden = Boolean(s)));
  const who = document.querySelector<HTMLElement>("[data-who]");
  if (who) who.textContent = s?.user.email ?? "";
  const here = location.pathname.split("/")[1];
  document.querySelectorAll<HTMLAnchorElement>(".site-header nav a").forEach((a) => {
    if (a.pathname.split("/")[1] === here) a.setAttribute("aria-current", "page");
  });

  if (!s) {
    checkedToken = null;
    writeCachedAdmin(null);
    setAdminVisible(false);
    return;
  }

  setAdminVisible(readCachedAdmin(s.user.id));
  if (checkedToken === s.access_token) return;
  checkedToken = s.access_token;

  const res = await api<{ is_admin?: boolean }>("/api/me").catch(() => null);
  const isAdmin = res?.ok === true && res.body?.is_admin === true;
  writeCachedAdmin(isAdmin ? s.user.id : null);
  setAdminVisible(isAdmin);
}

document.addEventListener("click", async (ev) => {
  const t = (ev.target as HTMLElement).closest("[data-sign-out]");
  if (!t) return;
  writeCachedAdmin(null);
  await supabase.auth.signOut();
  location.href = "/";
});

supabase.auth.onAuthStateChange(() => void header());
void header();
