// Builds the pages that come straight from the repository's own documents, so the site cannot
// drift away from them: README.md is cut into one page per section, docs/HOSTING.md becomes the
// hosting guide and CHANGELOG.md the changelog. The role pages and the home page are written
// by hand and live beside this folder.
//
// Everything written here is in .gitignore; it is made again on every build.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const site = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const repo = path.resolve(site, '..');
const read = file => fs.readFileSync(path.join(repo, file), 'utf8').replace(/\r\n/g, '\n');

// README section -> page. A section that is not listed is left out.
const PAGES = [
  { section: 'How it plays', path: '/guide/how-it-plays' },
  { section: 'Sabotages', path: '/guide/sabotages' },
  { section: 'Morph', path: '/guide/morph' },
  { section: 'Tasks', path: '/guide/tasks' },
  { section: 'Tablet and menus', path: '/guide/tablet' },
  { section: 'Emergency meetings', path: '/guide/emergency-meetings' },
  { section: 'Checkpoints', path: '/guide/checkpoints' },
  { section: 'Structure compass', path: '/guide/structure-compass' },
  { section: 'Piglin trades', path: '/guide/piglin-trades' },
  { section: 'Running a match', path: '/server/running-a-match' },
  { section: 'Commands', path: '/server/commands' },
  { section: 'Permissions', path: '/server/permissions', title: 'Permissions and LuckPerms' },
  { section: 'Settings worth knowing', path: '/server/settings', title: 'Settings' },
  { section: 'HUD and resource pack', path: '/server/hud-and-resource-pack' },
  { section: 'Meeting room and emergency button', path: '/server/meeting-room' },
  { section: 'Lobby', path: '/server/lobby' },
  { section: 'The game room', path: '/server/game-room' },
  { section: 'Lobby hats', path: '/server/lobby-hats' },
  { section: 'Lobby courses', path: '/server/lobby-courses' },
  { section: 'Things the plugin cannot enforce', path: '/server/limits' },
];
// Parts of the README that are about the author's own machine, not about the plugin.
const DROPPED_SUBSECTIONS = ['Finding seeds', 'Local test server'];
// README anchors whose section has a hand-written page instead.
const ELSEWHERE = { 'roles': '/roles/', 'build-and-install': '/install', 'where-to-start': '/' };
const HOSTING = '/server/hosting';
const CHANGELOG = '/changelog';
const SOURCE = 'https://github.com/eldor47/amongus-plugin-mc/blob/main/';

const slug = heading => heading.toLowerCase().replace(/`/g, '').replace(/[^a-z0-9 _-]/g, '').trim().replace(/ /g, '-');

/** Calls fn for every line outside a code fence; fenced lines are passed through as they are. */
function outsideFences(text, fn) {
  let fenced = false;
  return text.split('\n').map(line => {
    if (/^\s*(```|~~~)/.test(line)) {
      fenced = !fenced;
      return line;
    }
    return fenced ? line : fn(line);
  }).join('\n');
}

/** Cuts a document into its level-two sections: [{title, body}], body without the heading. */
function sections(text) {
  const out = [];
  let current = null;
  let fenced = false;
  for (const line of text.split('\n')) {
    if (/^\s*(```|~~~)/.test(line)) fenced = !fenced;
    const m = !fenced && line.match(/^## (.+)$/);
    if (m) {
      current = { title: m[1].trim(), lines: [] };
      out.push(current);
    } else if (current) {
      current.lines.push(line);
    }
  }
  return out.map(s => ({ title: s.title, body: s.lines.join('\n') }));
}

/** Removes the named level-three subsections, each up to the next heading of its level or above. */
function drop(body, titles) {
  const out = [];
  let skipping = false;
  let fenced = false;
  for (const line of body.split('\n')) {
    if (/^\s*(```|~~~)/.test(line)) fenced = !fenced;
    const m = !fenced && line.match(/^(#{2,3}) (.+)$/);
    if (m) skipping = titles.includes(m[2].trim());
    if (!skipping) out.push(line);
  }
  return out.join('\n');
}

// ---- where every heading of the README ends up ----
const readme = read('README.md');
const bySection = new Map(sections(readme).map(s => [s.title, s]));
const anchors = new Map(Object.entries(ELSEWHERE));
for (const page of PAGES) {
  const section = bySection.get(page.section);
  if (!section) throw new Error('README.md has no section "' + page.section + '"');
  page.body = drop(section.body, DROPPED_SUBSECTIONS);
  anchors.set(slug(page.section), page.path);
  outsideFences(page.body, line => {
    const m = line.match(/^#{3,4} (.+)$/);
    if (m) anchors.set(slug(m[1]), page.path + '#' + slug(m[1]));
    return line;
  });
}

const images = new Set();

/** Where a link in one of the repository's documents leads on the site; null = nowhere, keep the words only. */
function target(url) {
  if (/^(https?:|mailto:)/.test(url)) return url;
  const [file, anchor] = url.split('#');
  const name = file.replace(/^(\.\.\/|\.\/)+/, '');
  if (file === '' || name === 'README.md') {
    if (!anchor) return '/guide/how-it-plays';
    return anchors.get(anchor) ?? null;
  }
  if (name === 'docs/HOSTING.md' || name === 'HOSTING.md') return HOSTING + (anchor ? '#' + anchor : '');
  if (name === 'CHANGELOG.md') return CHANGELOG;
  if (/\.(png|jpg|gif|svg)$/.test(name)) {
    images.add(name.startsWith('docs/') ? name : 'docs/' + name);
    return '/img/' + path.basename(name);
  }
  // Any other file of the repository (config.yml, LICENSE, a doc): its page on GitHub.
  if (name && fs.existsSync(path.join(repo, name))) return SOURCE + name + (anchor ? '#' + anchor : '');
  return null;
}

/** Rewrites links, and keeps text such as <player> from being read as an HTML tag. */
function forSite(text) {
  return outsideFences(text, line => {
    // Code spans are left alone: split on backticks, and only touch the parts outside them.
    const parts = line.split('`');
    for (let i = 0; i < parts.length; i += 2) {
      parts[i] = parts[i].replace(/</g, '&lt;').replace(/\{\{/g, '&#123;&#123;');
    }
    return parts.join('`').replace(/(!?)\[((?:[^\]\\]|\\.)*)\]\(([^)\s]+)\)/g, (all, bang, words, url) => {
      const to = target(url);
      return to === null ? words : bang + '[' + words + '](' + to + ')';
    });
  });
}

/** One heading level up, so a page's parts are h2 and show in the page outline. */
const promote = body => outsideFences(body, line => line.replace(/^#(#{2,3}) /, '$1 '));

function write(pagePath, content) {
  const file = path.join(site, pagePath.replace(/^\//, '') + '.md');
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, content);
}

const NOTE = '<!-- Written by scripts/gen.mjs from the repository\'s documents. Edit those, not this file. -->\n';

for (const page of PAGES) {
  write(page.path, '---\noutline: [2, 3]\n---\n' + NOTE + '\n# ' + (page.title ?? page.section) + '\n' + forSite(promote(page.body)) + '\n');
}

// ---- hosting guide ----
const hosting = read('docs/HOSTING.md');
write(HOSTING, '---\noutline: [2, 3]\n---\n' + NOTE + '\n' + forSite(hosting) + '\n');

// ---- changelog ----
const changelog = read('CHANGELOG.md');
const entries = sections(changelog);
const intro = '# Changelog\n\nWhat changed in the plugin, newest first. This page is the repository\'s own changelog, '
  + 'so it is up to date with every release.\n';
write(CHANGELOG, '---\noutline: [2, 2]\n---\n' + NOTE + '\n' + intro + '\n'
  + entries.map(entry => '## ' + entry.title + '\n' + forSite(entry.body)).join('\n') + '\n');

// ---- pictures the documents show ----
fs.mkdirSync(path.join(site, 'public', 'img'), { recursive: true });
for (const image of images) {
  fs.copyFileSync(path.join(repo, image), path.join(site, 'public', 'img', path.basename(image)));
}

// ---- the picture on the home page: a crafting grid with a role's item in every slot ----
{
  // Minecraft item ids; the textures are the game's own, in public/items.
  const grid = ['iron_sword', 'totem_of_undying', 'nether_star', 'phantom_membrane', 'crossbow', 'brush', 'name_tag', 'compass', 'bell'];
  const rect = (x, y, w, h, fill) => `<rect x="${x}" y="${y}" width="${w}" height="${h}" fill="${fill}"/>`;
  let out = rect(0, 0, 64, 64, '#000000') + rect(1, 1, 62, 62, '#c6c6c6')
    + rect(1, 1, 62, 2, '#ffffff') + rect(1, 1, 2, 62, '#ffffff') + rect(1, 61, 62, 2, '#555555') + rect(61, 1, 2, 62, '#555555');
  grid.forEach((item, i) => {
    const x = 5 + (i % 3) * 18;
    const y = 5 + Math.floor(i / 3) * 18;
    out += rect(x, y, 18, 18, '#8b8b8b') + rect(x, y, 18, 1, '#373737') + rect(x, y, 1, 18, '#373737')
      + rect(x, y + 17, 18, 1, '#ffffff') + rect(x + 17, y, 1, 18, '#ffffff');
    // The texture goes into the file itself: a picture shown with <img> cannot load others.
    const png = fs.readFileSync(path.join(site, 'public', 'items', item + '.png')).toString('base64');
    out += `<image x="${x + 1}" y="${y + 1}" width="16" height="16" style="image-rendering:pixelated" href="data:image/png;base64,${png}"/>`;
  });
  fs.writeFileSync(path.join(site, 'public', 'hero.svg'),
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" shape-rendering="crispEdges">${out}</svg>\n`);
}

// ---- what the theme needs to know: the version, and the newest changelog entries ----
const version = (read('pom.xml').match(/<artifactId>speedrunimpostor<\/artifactId>\s*<version>([^<]+)<\/version>/) || [])[1] ?? '';
const requirements = {
  server: (readme.match(/\*\*Server:\*\* ([^\n(]+)/) || [])[1]?.trim() ?? '',
  java: (readme.match(/\*\*Java:\*\* ([^\n]+)/) || [])[1]?.trim() ?? '',
};
const latest = entries.slice(0, 3).map(entry => ({ title: entry.title, anchor: slug(entry.title) }));
fs.writeFileSync(path.join(site, '.vitepress', 'generated.json'), JSON.stringify({ version, requirements, latest }, null, 2) + '\n');

console.log('gen: ' + PAGES.length + ' pages from README.md, the hosting guide, the changelog (' + entries.length
  + ' entries), ' + images.size + ' picture(s); plugin version ' + version);
