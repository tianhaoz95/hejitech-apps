// Origami's installer: five steps, each drawn as its fold. Everything happens in this page:
// the release list (../releases.json), the picked file's SHA-256 (sha256-worker.js, nothing is uploaded),
// and the phone over WebUSB in fastboot (getvar product / unlocked). Writing the image is added with the
// first Pixel release (releases.json is empty until then); the steps before it work today.
(() => {
  const panel = document.getElementById("panel");
  const rail = [...document.querySelectorAll(".isteps li")];
  const art = document.getElementById("inst-fold");
  const PIXELS = { shiba: "Pixel 8", husky: "Pixel 8 Pro", akita: "Pixel 8a", tokay: "Pixel 9", caiman: "Pixel 9 Pro", komodo: "Pixel 9 Pro XL", comet: "Pixel 9 Pro Fold", tegu: "Pixel 9a" };
  const S = { step: 0, releases: null, file: null, hash: null, hashing: 0, device: null, deviceErr: null };
  const gb = (n) => (n / 1e9).toFixed(2) + " GB";
  const esc = (t) => String(t).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
  const arrow = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12h14M13 6l6 6-6 6"/></svg>`;
  let fold = null;

  fetch("../releases.json", { cache: "no-store" }).then((r) => (r.ok ? r.json() : { builds: [] })).catch(() => ({ builds: [] }))
    .then((j) => { S.releases = j.builds || []; render(); });

  const match = () => S.hash && S.releases?.find((b) => b.sha256 === S.hash);

  // Going to another step turns the panel like a page: forward from its right edge, back from its left.
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
  function go(i) {
    const fwd = i > S.step;
    S.step = i; render(); window.scrollTo({ top: 0, behavior: "smooth" });
    if (still) return;
    panel.animate([
      { transform: `perspective(1600px) rotateY(${fwd ? 38 : -38}deg) translateX(${fwd ? 4 : -4}%)`, opacity: 0, transformOrigin: fwd ? "100% 50%" : "0 50%" },
      { transform: "none", opacity: 1, transformOrigin: fwd ? "100% 50%" : "0 50%" },
    ], { duration: 520, easing: "cubic-bezier(.2,.75,.2,1)" });
  }

  function render() {
    rail.forEach((li, i) => { li.className = i < S.step ? "done" : i === S.step ? "now" : ""; li.querySelector(".n").textContent = i < S.step ? "✓" : "0" + (i + 1); });
    fold?.stop();
    fold = Fold.mount(art, { mode: "step", step: S.step, animate: true });
    const head = (h, p) => `<div class="mono">Step ${S.step + 1} of 5</div><h1>${h}</h1><p>${p}</p>`;
    const nav = (next, label = "Next", ok = true) => `<div class="iacts">${S.step ? `<button class="btn line" data-go="${S.step - 1}">Back</button>` : "<span></span>"}${next != null ? `<button class="btn go" data-go="${next}" ${ok ? "" : "disabled"}>${label} ${arrow}</button>` : ""}</div>`;
    const usb = "usb" in navigator;
    let html = "";
    if (S.step === 0) {
      html = head("Check your phone", "The first Pixel builds are planned for these phones. Use one you can erase: installing wipes it.") +
        `<div class="ibox">${Object.values(PIXELS).map((p) => `<div class="row"><b>${p}</b><span class="tag wait">planned</span></div>`).join("")}</div>
        <div class="ibox"><div class="row"><div><b>This browser</b><small>${usb ? "Has WebUSB: it can talk to the phone." : "Has no WebUSB. Open this page in Chrome or Edge on a computer."}</small></div><span class="tag ${usb ? "ok" : "bad"}">${usb ? "ready" : "not supported"}</span></div></div>` +
        nav(1, "My phone is on the list", usb);
    } else if (S.step === 1) {
      html = head("Turn on OEM unlocking", "This lets the installer unlock the bootloader. It's on the phone, before you plug it in.") +
        `<div class="ibox"><ol style="margin:0;padding-left:20px"><li>Settings → About phone → tap <b>Build number</b> seven times.</li><li>Settings → System → Developer options → turn on <b>OEM unlocking</b>.</li><li>If it's greyed out, the phone is carrier-locked and can't run Origami.</li></ol></div>` + nav(2, "It's on");
    } else if (S.step === 2) {
      const rel = S.releases || [];
      html = head("Download Origami", "Download the release file for your Pixel. Keep it in Downloads; you'll pick it on the next step.") +
        (S.releases === null ? `<div class="ibox"><small>Looking for releases…</small></div>`
          : rel.length ? `<div class="ibox">${rel.map((b) => `<div class="row"><div><b>${esc(PIXELS[b.device] || b.device)}</b><small class="file">${esc(b.name)} · ${gb(b.size)} · Origami ${esc(b.version)}</small></div><a class="btn line" href="${esc(b.url)}">Download</a></div>`).join("")}</div>`
          : `<div class="ibox"><div class="row"><div><b>No Pixel release yet</b><small>The first one will be listed here. You can still go on: the next step checks any file and the phone you plug in.</small></div><span class="tag wait">soon</span></div></div>`) +
        nav(3, rel.length ? "I've downloaded it" : "Go on anyway");
    } else if (S.step === 3) {
      const m = match(), dev = S.device;
      const fileBox = S.file
        ? `<div class="row"><div><b class="file">${esc(S.file.name)}</b><small>${gb(S.file.size)}</small></div>${S.hash ? (m ? `<span class="tag ok">✓ Origami ${esc(m.version)} · ${esc(PIXELS[m.device] || m.device)}</span>` : `<span class="tag bad">not a release file</span>`) : `<span class="tag wait">checking</span>`}</div>
           ${S.hash ? `<small class="file">SHA-256 ${S.hash}</small>` : `<div><small>SHA-256 against the release · ${gb(S.hashing)} of ${gb(S.file.size)}</small><div class="prog"><i style="width:${(100 * S.hashing) / S.file.size}%"></i></div></div>`}`
        : `<div class="row"><div><b>No file yet</b><small>Choose the .zip you downloaded.</small></div></div>`;
      const devBox = dev
        ? `<div class="row"><div><b>${esc(PIXELS[dev.product] || dev.product)}</b><small>In fastboot · bootloader ${dev.unlocked === "yes" ? "unlocked" : "locked"}${dev.serial ? " · " + esc(dev.serial) : ""}</small></div>${m && m.device !== dev.product ? `<span class="tag bad">file is for ${esc(PIXELS[m.device] || m.device)}</span>` : PIXELS[dev.product] ? `<span class="tag ok">supported</span>` : `<span class="tag bad">not supported</span>`}</div>`
        : `<div class="row"><div><b>No phone yet</b><small>Turn it off, then hold Power and Volume down until it shows the bootloader screen, and plug it in.</small></div><button class="btn line" id="connect">Connect</button></div>${S.deviceErr ? `<p class="warn">${esc(S.deviceErr)}</p>` : ""}`;
      html = head("Pick the file you downloaded", "Nothing leaves your computer: the page reads the file, checks it against the release, and later writes it to the phone over USB.") +
        `<input type="file" id="pick" accept=".zip"><div class="ibox">${fileBox}<div class="row"><span></span><button class="btn line" id="choose">${S.file ? "Choose another file" : "Choose the file"}</button></div></div>
        <div class="ibox">${devBox}</div>` + nav(4, "Next", !!(m && dev && m.device === dev.product));
    } else {
      html = head("Install", "The installer unlocks the bootloader (you confirm on the phone with the volume and power keys), writes Origami and its key, and locks the bootloader again. Keep the cable in for about 10 minutes.") +
        `<div class="ibox"><div class="row"><div><b>Writing comes with the first release</b><small>This page checks your file and your phone today. Writing the image is added together with the first Pixel build, so it's tested against a real one.</small></div><span class="tag wait">soon</span></div></div>` + nav(null);
    }
    panel.innerHTML = html;
    panel.querySelectorAll("[data-go]").forEach((b) => b.addEventListener("click", () => go(+b.dataset.go)));
    const pick = panel.querySelector("#pick");
    panel.querySelector("#choose")?.addEventListener("click", () => pick.click());
    pick?.addEventListener("change", () => pick.files[0] && hash(pick.files[0]));
    panel.querySelector("#connect")?.addEventListener("click", connect);
  }

  let worker = null;
  function hash(file) {
    worker?.terminate();
    Object.assign(S, { file, hash: null, hashing: 0 }); render();
    worker = new Worker("../js/sha256-worker.js");
    let last = 0;
    worker.onmessage = ({ data }) => {
      if (data.progress != null) { S.hashing = data.progress; if (performance.now() - last > 150) { last = performance.now(); render(); } }
      else if (data.hex) { S.hash = data.hex; render(); worker.terminate(); }
      else if (data.error) { S.file = null; render(); }
    };
    worker.postMessage({ file });
  }

  // Fastboot over WebUSB: the bootloader's interface is class 0xff, subclass 0x42, protocol 3.
  async function connect() {
    S.deviceErr = null;
    try {
      const d = await navigator.usb.requestDevice({ filters: [{ classCode: 0xff, subclassCode: 0x42, protocolCode: 0x03 }] });
      await d.open();
      if (!d.configuration) await d.selectConfiguration(1);
      const intf = d.configuration.interfaces.find((i) => i.alternates.some((a) => a.interfaceClass === 0xff && a.interfaceSubclass === 0x42 && a.interfaceProtocol === 3));
      await d.claimInterface(intf.interfaceNumber);
      const eps = intf.alternates[0].endpoints;
      const out = eps.find((e) => e.direction === "out").endpointNumber, inn = eps.find((e) => e.direction === "in").endpointNumber;
      const getvar = async (name) => {
        await d.transferOut(out, new TextEncoder().encode(`getvar:${name}`));
        for (;;) {
          const r = new TextDecoder().decode((await d.transferIn(inn, 64)).data);
          if (r.startsWith("INFO")) continue;
          if (r.startsWith("OKAY")) return r.slice(4).trim();
          return null;
        }
      };
      S.device = { product: await getvar("product"), unlocked: await getvar("unlocked"), serial: await getvar("serialno") };
    } catch (e) {
      if (e?.name !== "NotFoundError") S.deviceErr = `Couldn't talk to the phone: ${e?.message || e}. Is it on the bootloader screen? On Windows it may need Google's USB driver.`;
    }
    render();
  }

  render();
})();
