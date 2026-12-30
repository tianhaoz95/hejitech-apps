// Runs on every page: theme preference, header state (signed in, admin link) and sign-out.
import { api, currentSession, supabase } from "./supabase.ts";
import { initTheme } from "./theme.ts";

initTheme();

const ADMIN_CACHE_KEY = "folio.is_admin";
let checkedToken: string | null = null;

function setAdminVisible(show: boolean) {
  for (const n of document.querySelectorAll<HTMLElement>("[data-admin]")) n.hidden = !show;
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
    /* ignore private browsing storage errors */
  }
}

async function header() {
  const s = await currentSession();
  for (const n of document.querySelectorAll<HTMLElement>("[data-signed-in]")) n.hidden = !s;
  for (const n of document.querySelectorAll<HTMLElement>("[data-signed-out]")) n.hidden = !!s;
  for (const n of document.querySelectorAll<HTMLElement>("[data-who]")) n.textContent = s?.user.email ? `Signed in as ${s.user.email}.` : "";

  if (!s) {
    checkedToken = null;
    writeCachedAdmin(null);
    setAdminVisible(false);
    return;
  }

  // Avoid nav flicker between pages while re-verifying against /api/me once per page load.
  setAdminVisible(readCachedAdmin(s.user.id));
  if (checkedToken === s.access_token) return;
  checkedToken = s.access_token;

  try {
    const me = await api<{ id: string; is_admin?: boolean }>("/api/me");
    const isAdmin = me.is_admin === true;
    writeCachedAdmin(isAdmin ? s.user.id : null);
    setAdminVisible(isAdmin);
  } catch {
    setAdminVisible(false);
  }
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
