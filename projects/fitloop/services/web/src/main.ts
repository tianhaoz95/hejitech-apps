// Every page: header state (signed in or not) and sign-out.
import { currentSession, supabase } from "./supabase.ts";

async function header() {
  const s = await currentSession();
  document.querySelectorAll<HTMLElement>("[data-signed-in]").forEach((n) => (n.hidden = !s));
  document.querySelectorAll<HTMLElement>("[data-signed-out]").forEach((n) => (n.hidden = Boolean(s)));
  const who = document.querySelector<HTMLElement>("[data-who]");
  if (who) who.textContent = s?.user.email ?? "";
  document.querySelector("[data-sign-out]")?.addEventListener("click", async () => {
    await supabase.auth.signOut();
    location.href = "/";
  });
  const here = location.pathname.split("/")[1];
  document.querySelectorAll<HTMLAnchorElement>(".site-header nav a").forEach((a) => {
    if (a.pathname.split("/")[1] === here) a.setAttribute("aria-current", "page");
  });
  if (s) {
    try {
      const res = await fetch("/api/admin/me", { headers: { Authorization: `Bearer ${s.access_token}` } });
      if (res.ok) {
        const body = (await res.json()) as { is_admin?: boolean };
        if (body.is_admin) document.querySelectorAll<HTMLElement>("[data-admin]").forEach((n) => (n.hidden = false));
      }
    } catch {
      // Non-fatal: admin link stays hidden.
    }
  }
}
void header();
