// Which sites are blocked, with no browser code, so it can be tested.

/** `also` are other addresses of the same site. `on` ones are blocked from the start. */
export const SITES = [
  { host: 'instagram.com', name: 'Instagram', on: true },
  { host: 'youtube.com', name: 'YouTube', on: true, also: ['youtu.be'] },
  { host: 'facebook.com', name: 'Facebook', on: true, also: ['fb.watch'] },
  { host: 'x.com', name: 'X', on: true, also: ['twitter.com'] },
  { host: 'reddit.com', name: 'Reddit', on: true, also: ['redd.it'] },
  { host: 'tiktok.com', name: 'TikTok', on: true },
  { host: 'snapchat.com', name: 'Snapchat', on: true },
  { host: 'threads.com', name: 'Threads', on: true, also: ['threads.net'] },
  { host: 'pinterest.com', name: 'Pinterest', on: true },
  { host: 'tumblr.com', name: 'Tumblr', on: true },
  { host: 'bsky.app', name: 'Bluesky', on: true },
  { host: 'sharechat.com', name: 'ShareChat', on: true },
  { host: 'discord.com', name: 'Discord' },
  { host: 'linkedin.com', name: 'LinkedIn' },
  { host: 'twitch.tv', name: 'Twitch' },
  { host: 'quora.com', name: 'Quora' },
  { host: 'netflix.com', name: 'Netflix' },
  { host: 'primevideo.com', name: 'Prime Video' },
  { host: 'hotstar.com', name: 'JioHotstar' },
];

/** Parts of blocked sites that stay open: signing in to other sites with them, and Facebook's messages. */
export const OPEN_HOSTS = ['accounts.youtube.com', 'api.x.com', 'api.twitter.com', 'id.twitch.tv'];
export const OPEN_PATHS = {
  'facebook.com': ['messages', 'login', 'login.php', 'checkpoint', 'two_step_verification', 'privacy/consent', 'dialog/oauth', 'v*/dialog/oauth'],
  'instagram.com': ['oauth', 'accounts/login'],
  'x.com': ['i/oauth2', 'i/flow/login', 'oauth'],
  'twitter.com': ['i/oauth2', 'i/flow/login', 'oauth'],
  'reddit.com': ['api/v1/authorize', 'login'],
  'discord.com': ['oauth2', 'login'],
  'linkedin.com': ['oauth', 'login', 'uas', 'checkpoint'],
};
/** The same paths as the browser's own filters. Written-out patterns would be too big for it. */
export const openFilters = Object.entries(OPEN_PATHS).flatMap(([host, paths]) => paths.map(p => `||${host}/${p}^`));
const opens = (path, p) => new RegExp('^/' + p.replaceAll('.', '\\.').replace('*', '[^/]*') + '(/|$)').test(path);

const within = (host, site) => host === site || host.endsWith('.' + site);
export const name = host => SITES.find(s => s.host === host)?.name ?? host;
/** Every address that the chosen sites cover. */
export const addresses = sites => sites.flatMap(h => [h, ...(SITES.find(s => s.host === h)?.also ?? [])]);

/** The chosen site that `url` is part of, or null if it may open. */
export function blocked(url, sites) {
  let u;
  try { u = new URL(url); } catch { return null; }
  if (!/^https?:$/.test(u.protocol) || OPEN_HOSTS.some(h => within(u.hostname, h))) return null;
  const site = sites.find(s => addresses([s]).some(a => within(u.hostname, a)));
  if (!site) return null;
  return Object.entries(OPEN_PATHS).some(([h, paths]) => within(u.hostname, h) && paths.some(p => opens(u.pathname, p))) ? null : site;
}

/** Solving, search, mail, calls, messages, rides, payments and sign-in. The same idea as the app's essentials. */
const NEEDED = ['leetcode.com', 'neetcode.io', 'google.com', 'google.co.in', 'gmail.com', 'github.com', 'bing.com', 'duckduckgo.com',
  'whatsapp.com', 'telegram.org', 'messenger.com', 'signal.org', 'slack.com', 'zoom.us', 'outlook.com', 'live.com', 'office.com',
  'microsoft.com', 'microsoftonline.com', 'apple.com', 'icloud.com', 'proton.me', 'uber.com', 'olacabs.com', 'rapido.bike', 'paypal.com', 'paytm.com',
  'phonepe.com', 'razorpay.com', 'stripe.com', 'onlinesbi.sbi', 'irctc.co.in'];
const WORDS = /(^|[^a-z])([a-z]*bank[a-z]*|[a-z]*wallet|[a-z]*authenticator|[a-z]*pay|upi|emergency|safety|sos|health|medical|hospital|ambulance)([^a-z]|$)/;
const OFFICIAL = /(^|\.)(gov|nic|edu|ac|mil)(\.[a-z]{2})?$/;
/** Endings such as co.in, which would cover thousands of sites. */
const ENDING = /^(co|com|org|net|gov|ac|edu|nic|gen|firm|ind|res|or|ne|go)\.[a-z]{2}$/;

/** Turns whatever was typed or pasted into {host}, or {error} with a sentence. */
export function readSite(typed) {
  let host = '';
  try { host = new URL(/^[a-z]+:\/\//i.test(typed.trim()) ? typed.trim() : 'https://' + typed.trim()).hostname; } catch {}
  host = host.replace(/^(www|m)\./, '').replace(/\.$/, '');
  if (!/^([a-z0-9-]+\.)+[a-z][a-z0-9-]*$/.test(host) || ENDING.test(host)) return { error: 'Enter a site, such as 9gag.com.' };
  const known = SITES.find(s => addresses([s.host]).includes(host));
  if (known) return { host: known.host };
  if (NEEDED.some(n => within(host, n)) || WORDS.test(host) || OFFICIAL.test(host)) return { error: `${host} stays open, because you may need it.` };
  return { host };
}
