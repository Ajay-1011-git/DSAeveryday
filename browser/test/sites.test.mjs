import { test } from 'node:test';
import assert from 'node:assert/strict';
import { SITES, blocked, readSite, name } from '../extension/sites.js';

const { equal, ok } = assert;
const all = SITES.map(s => s.host);
test('blocked sites, on every address', () => {
  for (const [url, site] of Object.entries({
    'https://www.instagram.com/reels/': 'instagram.com', 'https://youtu.be/abc': 'youtube.com', 'https://m.youtube.com/watch?v=1': 'youtube.com',
    'https://twitter.com/home': 'x.com', 'https://old.reddit.com/r/all': 'reddit.com', 'https://www.facebook.com/': 'facebook.com', 'https://in.pinterest.com/': 'pinterest.com',
    'https://www.facebook.com/messagesfoo': 'facebook.com',
  })) equal(blocked(url, all), site, url);
});
test('what stays open', () => {
  for (const url of ['https://leetcode.com/problems/two-sum/', 'https://neetcode.io/', 'https://notyoutube.com/', 'https://netflix.com.example.org/', 'https://dropbox.com/',
    'https://www.facebook.com/messages/t/1', 'https://www.facebook.com/v19.0/dialog/oauth?client_id=1', 'https://accounts.youtube.com/accounts/SetSID', 'https://x.com/i/oauth2/authorize?x=1',
    'chrome://settings', 'file:///x', 'nonsense']) equal(blocked(url, all), null, url);
  equal(blocked('https://www.instagram.com/', ['youtube.com']), null, 'only chosen ones');
});
test('adding a site', () => {
  equal(readSite(' https://www.9gag.com/hot?x=1 ').host, '9gag.com'); equal(readSite('Twitter.com').host, 'x.com'); equal(readSite('news.ycombinator.com').host, 'news.ycombinator.com');
  for (const bad of ['', 'hello', 'com', 'co.in', 'javascript:alert(1)', 'a b.com', '127.0.0.1', 'localhost'])
    ok(readSite(bad).error, bad);
  for (const needed of ['leetcode.com', 'mail.google.com', 'web.whatsapp.com', 'hdfcbank.com', 'incometax.gov.in', 'iitb.ac.in', 'pay.google.com', 'whitehouse.gov'])
    ok(readSite(needed).error?.includes('stays open'), needed);
  equal(name('x.com'), 'X'); equal(name('9gag.com'), '9gag.com');
});
