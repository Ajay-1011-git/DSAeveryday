/** Makes an element. Text is always added as text, never as HTML. */
export function el(tag, props = {}, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) k in e && k !== 'list' ? e[k] = v : e.setAttribute(k, v);
  e.append(...children.filter(c => c !== null && c !== undefined));
  return e;
}
export const plural = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`;
export const problemUrl = p => `https://leetcode.com/problems/${p.slug}/`;
export const clock = hour => `${hour} am`;
export const time = seconds => new Date(seconds * 1000).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });

/** How the quilt looks now. Without a goal yet, nothing is red. */
export const look = (d, now) => {
  const all = d.rules.problems, solved = all.filter(p => p.slug in d.state.solved).length;
  return { total: all.length, solved, due: d.ready ? Math.min(d.rules.leftToday(d.state, now), all.length - solved) : 0 };
};
