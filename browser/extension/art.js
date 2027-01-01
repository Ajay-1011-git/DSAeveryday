// The app's Tiles artwork: each tile is a problem, laid from the bottom up. Red tiles are what's left today.

const PALETTE = ['#2F4FD0', '#E8B023', '#F0A9BB', '#1F7A58', '#ECE4D2'], HOT = '#FF4A26', ON_HOT = '#FFD0C0';
const OPEN = [0x22, 0x21, 0x1F], MET = [0x16, 0x38, 0x2C];

/** The same fixed sequence as in the app, so everyone's quilt has the same pattern. */
function random(seed) {
  let s = seed;
  return () => {
    s = s + 0x6D2B79F5 | 0;
    let t = Math.imul(s ^ s >>> 15, 1 | s);
    t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t;
    return ((t ^ t >>> 14) >>> 0) / 4294967296;
  };
}

function shape(c, kind, z) {
  const h = z / 2;
  c.beginPath();
  if (kind === 0) { c.moveTo(-h, -h); c.arc(-h, -h, z, 0, Math.PI / 2); c.closePath(); }
  else if (kind === 1) { c.arc(0, -h, h, 0, Math.PI); c.closePath(); }
  else if (kind === 2) {
    c.moveTo(-h, -h); c.arc(-h, -h, h, 0, Math.PI / 2); c.closePath();
    c.moveTo(h, h); c.arc(h, h, h, Math.PI, Math.PI * 1.5); c.closePath();
  } else if (kind === 3) { c.moveTo(-h, h); c.lineTo(h, h); c.lineTo(h, -h); c.closePath(); }
  else c.arc(0, 0, h * 0.62, 0, Math.PI * 2);
}

const smooth = x => { x = Math.min(1, Math.max(0, x)); return x * x * (3 - 2 * x); };

/** Draws into `canvas`, whatever its size. `t` runs from 0 to 1 while today gets done: the tiles turn and the ground goes green. */
export function quilt(canvas, { total, solved, due }, t = 0) {
  const ratio = devicePixelRatio || 1, w = canvas.clientWidth, h = canvas.clientHeight;
  if (!w || !h) return;
  canvas.width = w * ratio; canvas.height = h * ratio;
  const c = canvas.getContext('2d');
  c.scale(ratio, ratio);
  c.fillStyle = ground(t); c.fillRect(0, 0, w, h);
  let columns = 5;
  while (Math.ceil(total / columns) * w / columns > h) columns++;
  // Whole pixels, or thin lines would show between the tiles.
  const z = Math.ceil(w * ratio / columns) / ratio, rows = Math.ceil(total / columns), r = random(21);
  for (let i = 0; i < total; i++) {
    const a = r() * 5 | 0; let b = r() * 5 | 0; if (a === b) b = (a + 2) % 5;
    const kind = r() * 5 | 0, turn = r() * 4 | 0;
    const row = i / columns | 0, lit = i < solved, hot = !lit && i < solved + due;
    // Laid like a bricklayer would: left to right, then back again.
    const col = row % 2 ? columns - 1 - i % columns : i % columns;
    const e = smooth(t * 1.8 - (row + Math.abs(col - (columns - 1) / 2) * 0.8) / (rows + columns * 0.4) * 0.8);
    c.save();
    c.translate(col * z + z / 2, h - row * z - z / 2);
    if (lit || hot) { c.fillStyle = hot ? HOT : PALETTE[a]; c.fillRect(-z / 2 - 0.25, -z / 2 - 0.25, z + 0.5, z + 0.5); }
    c.rotate((turn + e) * Math.PI / 2);
    shape(c, kind, z);
    if (lit || hot) { c.fillStyle = hot ? ON_HOT : PALETTE[b]; c.fill(); }
    else { c.strokeStyle = 'rgba(236,228,210,.2)'; c.lineWidth = 1; c.stroke(); }
    c.restore();
  }
}
export const ground = t => `rgb(${OPEN.map((x, i) => Math.round(x + (MET[i] - x) * t))})`;
