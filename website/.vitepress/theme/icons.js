// The site's own pixel art: 12 by 12, one character a pixel, '.' for nothing. Drawn for this
// site; none of it is taken from the game's textures.

export const ICONS = {
  dagger: {
    colors: { w: '#f0f0f0', s: '#9aa4ae', g: '#ffd75e', b: '#7a5230' },
    rows: [
      '..........ww',
      '.........wsw',
      '........wsw.',
      '.......wsw..',
      '......wsw...',
      '.....wsw....',
      '.g..wsw.....',
      '.gg.sw......',
      '..ggg.......',
      '..bgg.......',
      '.bb.gg......',
      'bb...g......',
    ],
  },
  shield: {
    colors: { d: '#1d5566', l: '#5cd6ff', c: '#2f9cbd', w: '#e2f8ff' },
    rows: [
      '.dddddddddd.',
      'dllllllllccd',
      'dllwwllllccd',
      'dllwwllllccd',
      'dllllllllccd',
      'dllllllllccd',
      'dllllllllccd',
      '.dllllllccd.',
      '.dllllllccd.',
      '..dllllccd..',
      '...dllccd...',
      '....dddd....',
    ],
  },
  star: {
    colors: { y: '#ffd75e', o: '#c9962a' },
    rows: [
      '.....yy.....',
      '.....yy.....',
      '....yyyy....',
      'yyyyyyyyyyyy',
      '.yyyyyyyyyo.',
      '..yyyyyyoo..',
      '...yyyyoo...',
      '..yyyyyyoo..',
      '..yyy..ooo..',
      '.yyy....ooo.',
      '.yy......oo.',
      '............',
    ],
  },
  ghost: {
    colors: { p: '#c3aef5', q: '#9a82d8', k: '#241a3d' },
    rows: [
      '....pppp....',
      '..ppppppqq..',
      '.pppppppppq.',
      '.ppkkppkkpq.',
      '.ppkkppkkpq.',
      'ppppppppppqq',
      'ppppppppppqq',
      'ppppppppppqq',
      'ppppppppppqq',
      'ppppppppppqq',
      'pp.ppp.ppq.q',
      'p...p...q...',
    ],
  },
  crosshair: {
    colors: { r: '#ff5c5c' },
    rows: [
      '.....rr.....',
      '...rrrrrr...',
      '..rr.rr.rr..',
      '.rr..rr..rr.',
      '.r...rr...r.',
      'rrrrr..rrrrr',
      'rrrrr..rrrrr',
      '.r...rr...r.',
      '.rr..rr..rr.',
      '..rr.rr.rr..',
      '...rrrrrr...',
      '.....rr.....',
    ],
  },
  broom: {
    colors: { b: '#8a5a2b', y: '#e8cf7a', o: '#c2a34c' },
    rows: [
      '..........bb',
      '.........bb.',
      '........bb..',
      '.......bb...',
      '......bb....',
      '....obb.....',
      '...yyo......',
      '..yyyyo.....',
      '.yyyyyo.....',
      'yyyyyo......',
      'yyyyo.......',
      '.yyo........',
    ],
  },
  bolt: {
    colors: { y: '#ffd75e', o: '#d9a520' },
    rows: [
      '......yyyy..',
      '.....yyyo...',
      '....yyyo....',
      '...yyyo.....',
      '..yyyyyyyy..',
      '..ooooyyyo..',
      '.....yyyo...',
      '....yyyo....',
      '...yyyo.....',
      '...yyo......',
      '..yyo.......',
      '..yo........',
    ],
  },
  mask: {
    colors: { a: '#e9bd90', b: '#8fb8ff', k: '#262626' },
    rows: [
      '..aaaabbbb..',
      '.aaaaabbbbb.',
      'aaaaaabbbbbb',
      'aakkaabbkkbb',
      'aakkaabbkkbb',
      'aaaaaabbbbbb',
      'aaaaaabbbbbb',
      'aakaaabbbkbb',
      'aaakkkkkkbbb',
      '.aaaaabbbbb.',
      '..aaaabbbb..',
      '............',
    ],
  },
  compass: {
    colors: { d: '#3a4048', l: '#98a3b0', r: '#ff5c5c', w: '#f4f4f4' },
    rows: [
      '....dddd....',
      '..ddlllldd..',
      '.dlllrrllld.',
      '.dllrrrrlld.',
      'dlllrrrrllld',
      'dllllrrlllld',
      'dllllwwlllld',
      'dlllwwwwllld',
      '.dllwwwwlld.',
      '.dlllwwllld.',
      '..ddlllldd..',
      '....dddd....',
    ],
  },
  hat: {
    colors: { r: '#ff5c5c', g: '#66e07a', y: '#ffd75e' },
    rows: [
      'y..........y',
      'rr........gg',
      '.rr......gg.',
      '.rrr....ggg.',
      '..rrr..ggg..',
      '..rrrrgggg..',
      '.rrrrrggggg.',
      '.rrrrrggggg.',
      'yyyyyyyyyyyy',
      'yyyyyyyyyyyy',
      '............',
      '............',
    ],
  },
  heart: {
    colors: { a: '#5cd6ff', r: '#ff5c5c' },
    rows: [
      '.aaa....rrr.',
      'aaaaa..rrrrr',
      'aaaaaarrrrrr',
      'aaaaaarrrrrr',
      'aaaaaarrrrrr',
      '.aaaaarrrrr.',
      '..aaaarrrr..',
      '...aaarrr...',
      '....aarr....',
      '.....ar.....',
      '............',
      '............',
    ],
  },
  block: {
    colors: { g: '#66c94a', G: '#4ea336', b: '#8b5e3c', d: '#6f4a2e' },
    rows: [
      'gggggggggggg',
      'gGggggGgggGg',
      'ggGgggggGggg',
      'bgbbgbbgbbgb',
      'bbbbbbbbbbbb',
      'bbdbbbbbdbbb',
      'bbbbbdbbbbbb',
      'bdbbbbbbbbdb',
      'bbbbdbbbbbbb',
      'bbbbbbbdbbbb',
      'bbdbbbbbbbdb',
      'bbbbbbbbbbbb',
    ],
  },
  book: {
    colors: { c: '#7a4b2a', p: '#f1e6c8', l: '#b8a77c', r: '#ff5c5c' },
    rows: [
      '............',
      '.cccccccccc.',
      '.cppppcpppc.',
      '.cpllpcplpc.',
      '.cppppcpppc.',
      '.cpllpcplpc.',
      '.cppppcpppc.',
      '.cplppcplpc.',
      '.cppppcpppc.',
      '.cccccrcccc.',
      '.....rrr....',
      '............',
    ],
  },
  gear: {
    colors: { s: '#b9c0c9', d: '#6d7682' },
    rows: [
      '....ssss....',
      '.ss.ssss.ss.',
      '.ssssssssss.',
      '..sssddsss..',
      'ssssd..dssss',
      'sssd....dsss',
      'sssd....dsss',
      'ssssd..dssss',
      '..sssddsss..',
      '.ssssssssss.',
      '.ss.ssss.ss.',
      '....ssss....',
    ],
  },
};

/** The rectangles of an icon: one per run of equal pixels in a row. */
export function rects(name) {
  const icon = ICONS[name];
  if (!icon) {
    return [];
  }
  const out = [];
  icon.rows.forEach((row, y) => {
    let x = 0;
    while (x < row.length) {
      const c = row[x];
      let end = x + 1;
      while (end < row.length && row[end] === c) {
        end++;
      }
      if (c !== '.' && icon.colors[c]) {
        out.push({ x, y, width: end - x, fill: icon.colors[c] });
      }
      x = end;
    }
  });
  return out;
}

/** A standalone SVG file of an icon, for the favicon and the like. */
export function svg(name, background) {
  const body = rects(name).map(r => `<rect x="${r.x}" y="${r.y}" width="${r.width}" height="1" fill="${r.fill}"/>`).join('');
  const back = background ? `<rect x="-2" y="-2" width="16" height="16" fill="${background}"/>` : '';
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="-2 -2 16 16" shape-rendering="crispEdges">${back}${body}</svg>\n`;
}
