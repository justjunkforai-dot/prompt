extension WebDesk {
    /// What the computer shows. One page that needs nothing from anywhere else. File names only ever go in as text, never as part of the page.
    static let page = #"""
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="dark">
<title>Transformer</title>
<link rel="icon" href="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 32'%3E%3Crect width='32' height='32' rx='9' fill='%231b1c1f'/%3E%3Cpath d='M9 11h14M16 11v11' stroke='%23e8e8ea' stroke-width='3' stroke-linecap='round'/%3E%3C/svg%3E">
<style>
*, ::before, ::after { box-sizing: border-box }
[hidden] { display: none !important }
html { background: #09090b; -webkit-text-size-adjust: 100% }
body {
  margin: 0; min-height: 100vh; color: #f3f3f5; font: 16px/1.4 -apple-system, BlinkMacSystemFont, "Segoe UI", system-ui, sans-serif; -webkit-font-smoothing: antialiased;
  background: radial-gradient(640px 480px at 12% 0, rgba(255,255,255,.10), transparent), radial-gradient(760px 620px at 100% 72%, rgba(140,153,184,.13), transparent), linear-gradient(#1b1c1f, #09090b) fixed;
}
button, input { font: inherit; color: inherit }
button { cursor: pointer; border: 0; background: none }
a { color: inherit; text-decoration: none }
:focus-visible { outline: 2px solid #fff; outline-offset: 2px }
svg { width: 22px; height: 22px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; flex: none }
.pane { background: rgba(255,255,255,.065); border: 1px solid rgba(255,255,255,.10); border-top-color: rgba(255,255,255,.2); border-radius: 18px }
.silver { display: inline-flex; align-items: center; justify-content: center; gap: 8px; min-height: 46px; padding: 0 22px; border-radius: 23px; background: linear-gradient(#fff, #adadad); color: #000; font-weight: 600 }
.quiet { display: inline-flex; align-items: center; justify-content: center; gap: 8px; min-height: 46px; padding: 0 20px; border-radius: 23px; font-weight: 500 }
.silver:hover, .quiet:hover { filter: brightness(1.12) }
.silver:active, .quiet:active { transform: scale(.97) }
.silver:disabled { opacity: .4; cursor: default; filter: none }
.dim { color: rgba(243,243,245,.62) }

#door { min-height: 100vh; display: grid; place-items: center; padding: 24px }
#door form { width: 100%; max-width: 400px; padding: 36px 32px; text-align: center; border-radius: 30px }
#door h1 { margin: 0 0 8px; font-size: 26px; letter-spacing: -.02em }
#door p { margin: 0 0 26px }
#code { width: 100%; height: 72px; padding: 0 0 0 .38em; text-align: center; font-size: 34px; font-weight: 600; letter-spacing: .38em; font-variant-numeric: tabular-nums; border-radius: 18px; background: rgba(0,0,0,.35); border: 1px solid rgba(255,255,255,.16) }
#code::placeholder { color: rgba(255,255,255,.18) }
#door .silver { width: 100%; margin-top: 14px }
#wrong { min-height: 22px; margin: 14px 0 0 !important; font-size: 14px }

main { max-width: 920px; margin: 0 auto; padding: 34px 20px 170px }
header { display: flex; flex-wrap: wrap; align-items: flex-end; gap: 14px 18px; margin-bottom: 22px }
header div:first-child { flex: 1 1 300px; min-width: 0 }
h1 { margin: 0; font-size: 32px; line-height: 1.15; letter-spacing: -.025em; overflow-wrap: anywhere }
nav { display: flex; flex-wrap: wrap; gap: 2px 6px; margin-bottom: 6px; font-size: 14px; min-height: 20px }
nav a { color: rgba(243,243,245,.62) } nav a:hover { color: #fff }
.actions { display: flex; flex-wrap: wrap; gap: 10px }
ul { list-style: none; margin: 0; padding: 0 }
#list li { display: flex; align-items: center; margin-bottom: 8px; transition: background .12s }
#list li:hover { background: rgba(255,255,255,.12) }
#list .open { flex: 1; min-width: 0; display: flex; align-items: center; gap: 14px; padding: 12px 4px 12px 14px; border-radius: 18px }
.mark { width: 42px; height: 42px; display: grid; place-items: center; border-radius: 12px; background: rgba(255,255,255,.08); color: #dcdce0; flex: none }
.words { min-width: 0 }
.name { display: block; overflow-wrap: anywhere }
.more { display: block; font-size: 13px; font-variant-numeric: tabular-nums }
#list .get { width: 46px; height: 46px; margin-right: 10px; display: grid; place-items: center; border-radius: 50%; color: rgba(243,243,245,.62); flex: none }
#list .get:hover { background: rgba(255,255,255,.12); color: #fff }
#empty { padding: 72px 24px; text-align: center }
#empty b { display: block; font-size: 19px; margin-bottom: 4px }
footer { margin-top: 20px; font-size: 13px; text-align: center }

#tray { position: fixed; right: 20px; bottom: 20px; width: min(380px, calc(100vw - 40px)); max-height: 46vh; overflow: auto; padding: 14px 16px; background: rgba(20,21,24,.86); -webkit-backdrop-filter: blur(24px); backdrop-filter: blur(24px); box-shadow: 0 18px 50px rgba(0,0,0,.5); border-radius: 24px }
#tray h2 { display: flex; align-items: center; margin: 0; font-size: 15px } #tray h2 span { flex: 1 }
#tray h2 button, #tray li button { width: 34px; height: 34px; border-radius: 50%; color: rgba(243,243,245,.62) }
#tray li { display: grid; grid-template-columns: 1fr auto; align-items: center; padding-top: 8px; font-size: 14px }
#tray li .name { overflow: hidden; white-space: nowrap; text-overflow: ellipsis }
progress { grid-column: 1 / -1; width: 100%; height: 5px; appearance: none; -webkit-appearance: none; border: 0; border-radius: 3px; overflow: hidden; background: rgba(255,255,255,.14) }
progress::-webkit-progress-bar { background: rgba(255,255,255,.14) }
progress::-webkit-progress-value { background: linear-gradient(#fff, #b4b4b8); border-radius: 3px }
progress::-moz-progress-bar { background: #e6e6e9 }

#drop { position: fixed; inset: 0; display: grid; place-items: center; padding: 28px; background: rgba(9,9,11,.72); -webkit-backdrop-filter: blur(14px); backdrop-filter: blur(14px); pointer-events: none }
#drop div { width: 100%; height: 100%; display: grid; place-content: center; justify-items: center; gap: 12px; text-align: center; font-size: 24px; font-weight: 600; border: 2px dashed rgba(255,255,255,.4); border-radius: 34px; overflow-wrap: anywhere }
#drop svg { width: 44px; height: 44px }
#gone { position: fixed; left: 50%; top: 18px; transform: translateX(-50%); width: max-content; max-width: calc(100vw - 32px); padding: 12px 20px; background: rgba(20,21,24,.92); box-shadow: 0 12px 40px rgba(0,0,0,.5); font-size: 15px }
@media (max-width: 560px) { main { padding-top: 22px } h1 { font-size: 27px } .actions { width: 100% } .actions > * { flex: 1; padding: 0 12px; white-space: nowrap } }
@media (prefers-reduced-motion: reduce) { * { transition: none !important } }
</style>
</head>
<body>
<svg hidden>
  <symbol id="folder" viewBox="0 0 24 24"><path d="M3 7.5A2.5 2.5 0 0 1 5.5 5h3.8l2.2 2.5h7A2.5 2.5 0 0 1 21 10v6.5a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16.5z"/></symbol>
  <symbol id="image" viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="14" rx="3"/><circle cx="8.5" cy="10" r="1.5"/><path d="M4 17.5l4.5-4 3 2.5 4-4 5 4.5"/></symbol>
  <symbol id="video" viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="14" rx="3"/><path d="M10 9.3v5.4l4.7-2.7z"/></symbol>
  <symbol id="audio" viewBox="0 0 24 24"><path d="M4 10v4M8 7v10M12 4v16M16 8v8M20 10.5v3"/></symbol>
  <symbol id="archive" viewBox="0 0 24 24"><path d="M6 3h12a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM12 3v2M12 7.5v2M12 12v2"/><rect x="10" y="15" width="4" height="3.5" rx="1"/></symbol>
  <symbol id="table" viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M3 10h18M3 14.5h18M9.5 5v14"/></symbol>
  <symbol id="document" viewBox="0 0 24 24"><path d="M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM14 3v5h5M8.5 12.5h7M8.5 16h5"/></symbol>
  <symbol id="other" viewBox="0 0 24 24"><path d="M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM14 3v5h5"/></symbol>
  <symbol id="down" viewBox="0 0 24 24"><path d="M12 4v11M7.5 11l4.5 4.5 4.5-4.5M5 20h14"/></symbol>
  <symbol id="up" viewBox="0 0 24 24"><path d="M12 16V5M7.5 9L12 4.5 16.5 9M5 20h14"/></symbol>
</svg>

<section id="door" hidden>
  <form class="pane">
    <h1>Transformer</h1>
    <p class="dim">Enter the code from your iPhone.</p>
    <input id="code" inputmode="numeric" autocomplete="off" maxlength="7" placeholder="000000" aria-label="Code from your iPhone" aria-describedby="wrong">
    <button class="silver">Open</button>
    <p id="wrong" class="dim" role="alert"></p>
  </form>
</section>

<main hidden>
  <header>
    <div><nav aria-label="Folders"></nav><h1></h1></div>
    <div class="actions">
      <a id="all" class="quiet pane" download><svg><use href="#down"/></svg>Download all</a>
      <button id="choose" class="silver"><svg><use href="#up"/></svg>Send files</button>
      <input id="files" type="file" multiple hidden>
    </div>
  </header>
  <ul id="list"></ul>
  <div id="empty" class="pane" hidden><b>Nothing here yet</b><span class="dim">Drop files anywhere on this page to send them to your iPhone.</span></div>
  <footer id="free" class="dim"></footer>
</main>

<aside id="tray" class="pane" aria-live="polite" hidden><h2><span></span><button aria-label="Close">&#10005;</button></h2><ul></ul></aside>
<div id="drop" hidden><div><svg><use href="#up"/></svg><span></span></div></div>
<div id="gone" class="pane" role="alert" hidden></div>

<script>
"use strict";
const $ = (s) => document.querySelector(s);
const make = (tag, look, text) => { const e = document.createElement(tag); if (look) e.className = look; if (text !== undefined) e.textContent = text; return e; };
const marks = { folder: "folder", image: "image", video: "video", audio: "audio", archive: "archive", table: "table", pdf: "document", document: "document", text: "document", data: "document", subtitle: "document" };
function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg"), use = document.createElementNS("http://www.w3.org/2000/svg", "use");
  use.setAttribute("href", "#" + name); svg.append(use); svg.setAttribute("aria-hidden", "true");
  return svg;
}
function size(n) {
  if (n < 1000) return n + (n === 1 ? " byte" : " bytes");
  let unit = -1;
  do { n /= 1000; unit++; } while (n >= 999.5 && unit < 3);
  return (n < 10 ? n.toFixed(1) : Math.round(n)) + " " + ["KB", "MB", "GB", "TB"][unit];
}
const order = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });
const day = new Intl.DateTimeFormat(undefined, { dateStyle: "medium" });

/* The folder on screen is in the address, so that the browser's back button works. */
let folder = [], isIn = false, asked = 0;
const place = () => location.hash.slice(1).split("/").filter(Boolean).map((p) => { try { return decodeURIComponent(p); } catch { return p; } });
const path = (parts) => parts.map(encodeURIComponent).join("/");
function say(text) { $("#gone").textContent = text; $("#gone").hidden = !text; }
const lost = "The iPhone doesn’t answer. Keep “Send to a computer” open there.";

function door() { isIn = false; $("main").hidden = true; $("#door").hidden = false; $("#code").focus(); }

async function load() {
  const wanted = place(), mine = ++asked;
  let answer, found;
  try {
    answer = await fetch("/list/" + path(wanted), { cache: "no-store" });
    if (mine !== asked) return;
    if (answer.status === 401) { say(""); return door(); }
    if (answer.status === 404 && wanted.length) { location.hash = path(wanted.slice(0, -1)); return; }
    found = await answer.json();
  } catch { if (mine === asked) say(lost); return; }
  if (mine !== asked) return;
  say(""); isIn = true; folder = wanted;
  show(found);
}

function show(found) {
  $("#door").hidden = true; $("main").hidden = false;
  document.title = folder.length ? folder[folder.length - 1] + " – Transformer" : "Transformer";
  $("main h1").textContent = folder.length ? folder[folder.length - 1] : "Your iPhone";
  const nav = $("nav"); nav.replaceChildren();
  folder.forEach((_, n) => {
    const a = make("a", "", n ? folder[n - 1] : "Your iPhone"); a.href = "#" + path(folder.slice(0, n));
    if (n) nav.append(make("span", "dim", "›")); nav.append(a);
  });
  const items = found.items.sort((a, b) => (b.kind === "folder") - (a.kind === "folder") || order.compare(a.name, b.name));
  $("#list").replaceChildren(...items.map(row));
  $("#empty").hidden = items.length > 0; $("#all").hidden = !items.length;
  $("#all").href = "/zip/" + path(folder);
  $("#free").textContent = found.free ? size(found.free) + " free on the iPhone" : "";
}

function row(item) {
  const li = make("li", "pane"), isFolder = item.kind === "folder", whole = path([...folder, item.name]);
  const open = make("a", "open"), mark = make("span", "mark"), words = make("span", "words"), get = make("a", "get");
  mark.append(icon(marks[item.kind] || "other"));
  words.append(make("span", "name", item.name), make("span", "more dim", isFolder ? item.count === 1 ? "1 item" : item.count + " items" : size(item.size) + " · " + day.format(item.date * 1000)));
  open.append(mark, words);
  open.href = isFolder ? "#" + whole : "/file/" + whole;
  if (!isFolder) open.download = item.name;
  get.href = (isFolder ? "/zip/" : "/file/") + whole; get.download = isFolder ? item.name + ".zip" : item.name;
  get.title = isFolder ? "Download as zip" : "Download"; get.setAttribute("aria-label", get.title + ": " + item.name);
  get.append(icon("down"));
  li.append(open, get);
  return li;
}

/* The code */
$("#door form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const input = $("#code"), button = $("#door button"), code = input.value.replace(/\D/g, "");
  if (code.length !== 6) { $("#wrong").textContent = "The code has 6 digits."; return input.focus(); }
  button.disabled = true; $("#wrong").textContent = "";
  try {
    const answer = await fetch("/code", { method: "POST", body: code });
    if (answer.ok) { input.value = ""; await load(); if (!isIn) $("#wrong").textContent = "This page needs cookies to remember the code."; }
    else { $("#wrong").textContent = await answer.text(); input.select(); }
  } catch { $("#wrong").textContent = lost; }
  button.disabled = false;
});
$("#code").addEventListener("input", (e) => { if (e.target.value.replace(/\D/g, "").length === 6 && !$("#door button").disabled) $("#door form").requestSubmit(); });

/* Sending, one after the other */
const line = []; let sending = null, sent = 0, failed = 0;
function add(files) {
  const here = folder.slice();
  for (const { file, path: parts } of files) {
    const li = make("li"), name = make("span", "name", file.name), stop = make("button", "", "✕"), bar = make("progress");
    bar.max = 1; bar.value = 0; stop.setAttribute("aria-label", "Stop " + file.name);
    li.append(name, stop, bar); $("#tray ul").append(li);
    const job = { file, parts: [...here, ...parts], li, bar, name };
    stop.onclick = () => { if (job.request) job.request.abort(); else { const n = line.indexOf(job); if (n >= 0) line.splice(n, 1); li.remove(); count(); } };
    line.push(job);
  }
  next();
}
function count() {
  const left = line.length + (sending ? 1 : 0);
  $("#tray").hidden = !left && !sent && !failed;
  $("#tray h2 span").textContent = left ? (left === 1 ? "Sending 1 file" : "Sending " + left + " files") : (sent === 1 ? "1 file sent" : sent + " files sent") + (failed ? ", " + failed + " didn’t work" : "");
  $("#tray h2 button").hidden = left > 0;
}
function next() {
  if (sending || !line.length) return count();
  const job = sending = line.shift(), request = job.request = new XMLHttpRequest();
  count(); job.li.scrollIntoView({ block: "nearest" });
  request.open("PUT", "/file/" + path(job.parts));
  request.setRequestHeader("Content-Type", "application/octet-stream");
  request.upload.onprogress = (e) => { if (e.lengthComputable && e.total) job.bar.value = e.loaded / e.total; };
  const end = (problem) => {
    sending = null; job.request = null;
    if (problem === null) { job.li.remove(); }
    else if (problem) { failed++; job.bar.remove(); job.li.querySelector("button").onclick = () => job.li.remove(); job.li.append(make("span", "more dim", problem)); }
    else { sent++; job.li.remove(); }
    next();
    if (!sending || sent % 10 === 0) load();
  };
  request.onload = () => { if (request.status === 401) door(); end(request.status === 201 ? "" : request.responseText || "It didn’t work."); };
  request.onerror = () => end(lost);
  request.onabort = () => end(null);
  request.send(job.file);
}
$("#tray h2 button").onclick = () => { sent = failed = 0; $("#tray ul").replaceChildren(); count(); };
$("#choose").onclick = () => $("#files").click();
$("#files").onchange = (e) => { add([...e.target.files].map((file) => ({ file, path: [file.name] }))); e.target.value = ""; };
addEventListener("beforeunload", (e) => { if (sending) e.preventDefault(); });

/* Dropped folders come with everything that's in them. */
async function unfold(entry, above, out) {
  if (entry.name.startsWith(".")) return;
  if (entry.isFile) { const file = await new Promise((ok, no) => entry.file(ok, no)); out.push({ file, path: [...above, entry.name] }); return; }
  const reader = entry.createReader();
  for (;;) {
    const some = await new Promise((ok, no) => reader.readEntries(ok, no));
    if (!some.length) break;
    for (const inner of some) await unfold(inner, [...above, entry.name], out);
  }
}
const hasFiles = (e) => isIn && e.dataTransfer && [...e.dataTransfer.types].includes("Files");
let depth = 0;
addEventListener("dragenter", (e) => { if (!hasFiles(e)) return; e.preventDefault(); depth++; $("#drop span").textContent = folder.length ? "Drop to send to “" + folder[folder.length - 1] + "”" : "Drop to send to your iPhone"; $("#drop").hidden = false; });
addEventListener("dragover", (e) => { if (hasFiles(e)) { e.preventDefault(); e.dataTransfer.dropEffect = "copy"; } });
addEventListener("dragleave", (e) => { if (hasFiles(e) && --depth <= 0) { depth = 0; $("#drop").hidden = true; } });
addEventListener("drop", async (e) => {
  if (!hasFiles(e)) return;
  e.preventDefault(); depth = 0; $("#drop").hidden = true;
  const entries = [...e.dataTransfer.items].map((i) => i.webkitGetAsEntry && i.webkitGetAsEntry()).filter(Boolean), plain = [...e.dataTransfer.files], out = [];
  try { for (const entry of entries) await unfold(entry, [], out); } catch { say("Something in there couldn’t be read."); }
  add(entries.length ? out : plain.map((file) => ({ file, path: [file.name] })));
});

addEventListener("hashchange", load);
/* What changed on the iPhone in the meantime. */
addEventListener("focus", () => { if (isIn && !sending) load(); });
load();
</script>
</body>
</html>
"""#
}
