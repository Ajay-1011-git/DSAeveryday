// New versions from GitHub. Browsers only update extensions from their own store by themselves, but one that runs from a
// folder is read again from there when it restarts. So the person points to that folder once, and from then on
// "Update now" puts the new files in it.
import { load, save, now } from './store.js';

const PLACES = ['https://api.github.com/repos/Ajay-1011-git/DSAeveryday/contents/', 'https://raw.githubusercontent.com/Ajay-1011-git/DSAeveryday/main/'];
export const DOWNLOAD = 'https://github.com/Ajay-1011-git/DSAeveryday/raw/main/DSA-Everyday-Browser.zip';
const HOURS = 3600_000;

/** GitHub's API first, because its file server hands out old files for minutes after a release. */
async function fetchFile(name) {
  for (const place of PLACES) try {
    const r = await fetch(place + name, { headers: { Accept: 'application/vnd.github.raw' }, cache: 'no-store', signal: AbortSignal.timeout(20_000) });
    if (r.ok) return new Uint8Array(await r.arrayBuffer());
  } catch {}
  throw new Error('GitHub can’t be reached');
}

export const newer = (a, b) => { const [x, y] = [a, b].map(v => v.split('.').map(Number)); for (let i = 0; i < 4; i++) if ((x[i] ?? 0) !== (y[i] ?? 0)) return (x[i] ?? 0) > (y[i] ?? 0); return false; };

/** What latest-browser.txt says: the version, the SHA-256 of the zip, and what's new. Null for anything else, such as an error page. */
export function readLatest(text) {
  const [version, sha, ...news] = text.trim().split('\n').map(l => l.trim());
  return /^\d+(\.\d+){1,3}$/.test(version) && /^[0-9a-f]{64}$/.test(sha) && news.length ? { version, sha, news: news.join(' ') } : null;
}

/** Looks every six hours, or after ten minutes when a page is opened. */
export async function newest(force, atOnce) {
  const { updateChecked } = await load(), t = Date.now();
  if (!atOnce && t - updateChecked >= 0 && t - updateChecked < (force ? HOURS / 6 : 6 * HOURS)) return;
  await save({ updateChecked: t });
  const latest = readLatest(new TextDecoder().decode(await fetchFile('latest-browser.txt')));
  if (latest) await save({ update: newer(latest.version, chrome.runtime.getManifest().version) ? latest : null });
}
/** The newer version to offer, unless the answer was "later" today. */
export const due = d => d.update && newer(d.update.version, chrome.runtime.getManifest().version) && d.updateLater !== d.rules.day(now()) ? d.update : null;

/** The files in a zip, without the folder they're all in. */
export async function unzip(zip) {
  const v = new DataView(zip.buffer, zip.byteOffset, zip.byteLength), files = new Map();
  let end = zip.length - 22;
  while (end >= 0 && v.getUint32(end, true) !== 0x06054b50) end--;
  if (end < 0) throw new Error('Not a zip');
  let at = v.getUint32(end + 16, true);
  for (let i = v.getUint16(end + 10, true); i > 0; i--) {
    const size = v.getUint32(at + 20, true), named = v.getUint16(at + 28, true), from = v.getUint32(at + 42, true);
    const name = new TextDecoder().decode(zip.subarray(at + 46, at + 46 + named)).split('/').slice(1).join('/');
    const start = from + 30 + v.getUint16(from + 26, true) + v.getUint16(from + 28, true), data = zip.slice(start, start + size);
    if (name && !name.endsWith('/')) {
      if (name.split('/').some(p => p === '..' || p === '')) throw new Error('A strange name in the zip');
      files.set(name, v.getUint16(at + 10, true) === 8 ? new Uint8Array(await new Response(new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'))).arrayBuffer()) : data);
    }
    at += 46 + named + v.getUint16(at + 30, true) + v.getUint16(at + 32, true);
  }
  return files;
}

// Only in a page, because the browser asks the person

export const canUpdate = () => 'showDirectoryPicker' in globalThis;
class Say extends Error {}

/** The one thing that can't be kept in the usual storage: the browser's handle for the chosen folder. */
function kept(value) {
  return new Promise((done, fail) => {
    const open = indexedDB.open('update', 1);
    open.onupgradeneeded = () => open.result.createObjectStore('folder');
    open.onerror = () => fail(open.error);
    open.onsuccess = () => {
      const db = open.result;
      try {
        const store = db.transaction('folder', 'readwrite').objectStore('folder'), r = value === undefined ? store.get(1) : store.put(value, 1);
        r.onsuccess = () => done(r.result);
        r.onerror = () => fail(r.error);
      } catch (e) { fail(e); } finally { db.close(); } // Closes once the request is through.
    };
  });
}

async function write(folder, name, data) {
  const parts = name.split('/'), file = parts.pop();
  for (const p of parts) folder = await folder.getDirectoryHandle(p, { create: true });
  const w = await (await folder.getFileHandle(file, { create: true })).createWritable();
  await w.write(data);
  await w.close();
}

/** Whether `folder` is the one this extension runs from: a note left there can be read back from here. */
async function isOurs(folder) {
  try {
    const manifest = JSON.parse(await (await (await folder.getFileHandle('manifest.json')).getFile()).text());
    if (manifest.key !== chrome.runtime.getManifest().key) return false;
    const note = crypto.randomUUID();
    await write(folder, 'folder-check.txt', note);
    const back = await fetch(chrome.runtime.getURL('folder-check.txt'), { cache: 'no-store' }).then(r => r.text()).catch(() => '');
    await folder.removeEntry('folder-check.txt');
    return back === note;
  } catch (e) { if (e.name === 'NotFoundError' || e instanceof SyntaxError) return false; throw e; }
}

/** From a click. Returns a sentence if it didn't work; otherwise the extension restarts as the new version. */
export async function install(latest, pick = () => showDirectoryPicker({ id: 'extension', mode: 'readwrite' })) {
  try {
    let folder = await kept().catch(() => null);
    if (folder && await folder.queryPermission({ mode: 'readwrite' }) !== 'granted' && await folder.requestPermission({ mode: 'readwrite' }) !== 'granted') throw new Say('The browser needs your OK to change the folder. Try again and allow it.');
    if (!folder || !await isOurs(folder)) {
      // Moved or deleted. Forgotten first, because asking for another may need a new click.
      if (folder) await kept(null).catch(() => {});
      folder = await pick().catch(e => { throw e.name === 'SecurityError' ? new Say('The folder isn’t where it was. Click “Update now” again and choose it.') : e; });
      if (!await isOurs(folder)) throw new Say('That isn’t the folder the extension runs from. Choose the “DSA Everyday Browser” folder you loaded it from.');
      // Not being able to remember it only means choosing it again next time.
      await kept(folder).catch(() => {});
    }
    const zip = await fetchFile('DSA-Everyday-Browser.zip');
    const sha = [...new Uint8Array(await crypto.subtle.digest('SHA-256', zip))].map(b => b.toString(16).padStart(2, '0')).join('');
    // For a few minutes after a release GitHub may still hand out the old file.
    if (sha !== latest.sha) throw new Say('GitHub isn’t handing out the new version yet. Try again in a few minutes.');
    const files = await unzip(zip), manifest = JSON.parse(new TextDecoder().decode(files.get('manifest.json')));
    if (manifest.key !== chrome.runtime.getManifest().key || manifest.version !== latest.version) throw new Error('Not the right extension');
    // Last, so an update that is cut short still counts as the old version and is offered again.
    const last = files.get('manifest.json');
    files.delete('manifest.json');
    for (const [name, data] of files) await write(folder, name, data);
    await write(folder, 'manifest.json', last);
    await save({ updated: latest.version, update: null });
    chrome.runtime.reload();
    return null;
  } catch (e) {
    if (e instanceof Say) return e.message;
    if (e.name === 'AbortError') return '';
    console.warn(e);
    return 'The update didn’t work. Check your internet and try again.';
  }
}
