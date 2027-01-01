const URL_ = 'https://leetcode.com/graphql/';
const RECENT = 'query($u:String!){matchedUser(username:$u){username} recentAcSubmissionList(username:$u,limit:20){title titleSlug timestamp}}';
const MINE = '{userStatus{username isSignedIn} questionList(categorySlug:"",limit:5000,skip:0,filters:{status:AC}){data{titleSlug}}}';

const json = async (url, options) => {
  const r = await fetch(url, { ...options, signal: AbortSignal.timeout(15_000) });
  if (!r.ok) throw new Error(`LeetCode answered ${r.status}`);
  return r.json();
};

/** The newest accepted solutions, at most 20: {list}, or {missing: true} if there is no such user. Throws when offline. */
export async function recent(username) {
  const { data, errors } = await json(URL_, {
    method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ query: RECENT, variables: { u: username } }),
  });
  if (data && !data.matchedUser && JSON.stringify(errors ?? '').includes('does not exist')) return { missing: true };
  if (!data?.matchedUser || !data.recentAcSubmissionList) throw new Error('LeetCode sent something unexpected');
  return { list: data.recentAcSubmissionList.map(s => ({ title: s.title, slug: s.titleSlug, time: Number(s.timestamp) })) };
}

/** Who is signed in to LeetCode in this browser and everything they ever solved, or null. */
export async function signedIn() {
  try {
    const { data } = await json(URL_ + '?query=' + encodeURIComponent(MINE), { credentials: 'include' });
    return data.userStatus.isSignedIn ? { username: data.userStatus.username, solved: data.questionList.data.map(q => q.titleSlug) } : null;
  } catch { return null; }
}
