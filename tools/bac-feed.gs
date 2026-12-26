/**
 * BAC feed for sg-launcher.
 *
 * Lives in the Gmail account that gets the BAC Credomatic emails (alejo.caste@gmail.com).
 * The launcher asks it for the BAC transaction emails since a moment, and it answers with
 * their text. It only reads; it never sends, labels or deletes anything.
 *
 * Setup (once, easiest on the laptop):
 *  1. script.google.com → New project → paste this whole file → Save.
 *  2. Deploy → New deployment → type: Web app.
 *       Execute as: Me.  Who has access: Anyone.  → Deploy, allow Gmail access.
 *  3. Copy the "Web app" link it shows (it ends in /exec; also under Deploy → Manage deployments).
 *  4. In the editor pick the function `link` → Run. The log shows your key: put it right after /exec.
 *  5. Get that whole link onto the phone's clipboard, then in SG: Settings → BAC CARD FEED → tap.
 *
 * The key is made on the first run and kept in this script's properties, so without the full
 * link nobody gets an answer. To cut off an old link, run `newKey` and paste the new one.
 */

const SENDER = 'notificacion_hn@baccredomatic.com';

function key_() {
  const p = PropertiesService.getScriptProperties();
  let k = p.getProperty('KEY');
  if (!k) {
    k = Utilities.getUuid().replace(/-/g, '') + Utilities.getUuid().replace(/-/g, '');
    p.setProperty('KEY', k);
  }
  return k;
}

/**
 * Run this after deploying: logs the key that goes after the link. (Not the link itself: asked from
 * the editor, Google answers with its private test link, which the phone can't open.)
 */
function link() {
  Logger.log('Copy the Web app link (Deploy → Manage deployments, ends in /exec) and add this to its end:');
  Logger.log('?key=' + key_());
}

/** Makes a new key (old links stop working), then logs it. */
function newKey() {
  PropertiesService.getScriptProperties().deleteProperty('KEY');
  link();
}

function doGet(e) {
  const p = (e && e.parameter) || {};
  if (p.key !== key_()) return json_({ error: 'wrong key' });

  const since = Number(p.since) || Date.now() - 30 * 86400000;
  const q = 'from:' + SENDER + ' after:' + Math.floor(since / 1000);
  const items = [];
  let start = 0;
  while (start < 500) {
    const threads = GmailApp.search(q, start, 100);
    threads.forEach(function (t) {
      t.getMessages().forEach(function (m) {
        if (m.getDate().getTime() < since) return;
        if (m.getFrom().toLowerCase().indexOf(SENDER) < 0) return;
        let body = m.getPlainBody();
        // the movement is at the top; the rest is phone numbers and social links
        const cut = [body.indexOf('Para consultas'), body.indexOf('Este comunicado')].filter(function (i) { return i > 0; });
        if (cut.length) body = body.slice(0, Math.min.apply(null, cut));
        items.push({ id: m.getId(), at: m.getDate().getTime(), body: body.slice(0, 2000) });
      });
    });
    if (threads.length < 100) break;
    start += 100;
  }
  items.sort(function (a, b) { return a.at - b.at; });
  return json_({ items: items });
}

function json_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}
