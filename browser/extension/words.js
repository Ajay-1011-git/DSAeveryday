export const plural = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`;
export const dayCount = n => plural(n, 'day');
/** A day such as Fri 1 Jan. */
export const short = day => { const [y, m, d] = day.split('-').map(Number); return new Date(y, m - 1, d).toLocaleDateString('en-GB', { weekday: 'short', day: 'numeric', month: 'short' }).replace(',', ''); };
export const clock = hour => `${hour} am`;
export const time = seconds => new Date(seconds * 1000).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
