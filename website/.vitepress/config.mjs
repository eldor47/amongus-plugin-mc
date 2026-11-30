import { defineConfig } from 'vitepress';
import fs from 'node:fs';
import { ROLES } from './theme/roles.js';

// Written by scripts/gen.mjs before every build: the plugin's version and its newest changelog entries.
const generated = JSON.parse(fs.readFileSync(new URL('./generated.json', import.meta.url), 'utf8'));

const roleLinks = side => ROLES.filter(role => role.side === side).map(role => ({ text: role.name, link: '/roles/' + role.id }));

const sidebar = [
  {
    text: 'Start here',
    items: [
      { text: 'Your first match', link: '/getting-started' },
      { text: 'Playing the impostor', link: '/impostor' },
      { text: 'Menus and tools', link: '/menus' },
      { text: 'What it is', link: '/guide/how-it-plays' },
      { text: 'Install it on a server', link: '/install' },
    ],
  },
  {
    text: 'Roles',
    items: [
      { text: 'All roles', link: '/roles/' },
      { text: 'Impostor roles', collapsed: false, items: roleLinks('impostor') },
      { text: 'Crew roles', collapsed: false, items: roleLinks('crew') },
      { text: 'On nobody\'s side', collapsed: false, items: roleLinks('alone') },
    ],
  },
  {
    text: 'Abilities and rules',
    items: [
      { text: 'How it plays', link: '/guide/how-it-plays' },
      { text: 'Sabotages', link: '/guide/sabotages' },
      { text: 'Morph', link: '/guide/morph' },
      { text: 'Tasks and objectives', link: '/guide/tasks' },
      { text: 'Tablet and menus', link: '/guide/tablet' },
      { text: 'Emergency meetings', link: '/guide/emergency-meetings' },
      { text: 'Checkpoints', link: '/guide/checkpoints' },
      { text: 'Structure compass', link: '/guide/structure-compass' },
      { text: 'Piglin trades', link: '/guide/piglin-trades' },
    ],
  },
  {
    text: 'Server owners',
    items: [
      { text: 'Install', link: '/install' },
      { text: 'Hosting guide', link: '/server/hosting' },
      { text: 'Running a match', link: '/server/running-a-match' },
      { text: 'Commands', link: '/server/commands' },
      { text: 'Permissions and LuckPerms', link: '/server/permissions' },
      { text: 'Settings', link: '/server/settings' },
      { text: 'HUD and resource pack', link: '/server/hud-and-resource-pack' },
      { text: 'Meeting room', link: '/server/meeting-room' },
      { text: 'Lobby', link: '/server/lobby' },
      { text: 'The game room', link: '/server/game-room' },
      { text: 'Lobby hats', link: '/server/lobby-hats' },
      { text: 'Lobby courses', link: '/server/lobby-courses' },
      { text: 'What it cannot enforce', link: '/server/limits' },
    ],
  },
  {
    text: 'Project',
    items: [{ text: 'Changelog', link: '/changelog' }],
  },
];

export default defineConfig({
  title: 'Speedrun Impostor',
  description: 'A Minecraft speedrun where one of you is the impostor. The wiki for the Paper plugin: every role and ability, and how to run it on your server.',
  lang: 'en-US',
  cleanUrls: true,
  appearance: 'force-dark',
  lastUpdated: false,
  head: [
    ['link', { rel: 'icon', type: 'image/png', href: '/items/iron_sword.png' }],
    ['link', { rel: 'preconnect', href: 'https://fonts.googleapis.com' }],
    ['link', { rel: 'preconnect', href: 'https://fonts.gstatic.com', crossorigin: '' }],
    ['link', { rel: 'stylesheet', href: 'https://fonts.googleapis.com/css2?family=Pixelify+Sans:wght@400;600;700&display=swap' }],
    ['meta', { name: 'theme-color', content: '#1a1c1a' }],
  ],
  themeConfig: {
    logo: '/items/iron_sword.png',
    siteTitle: 'Speedrun Impostor',
    nav: [
      { text: 'Roles', link: '/roles/', activeMatch: '^/roles/' },
      { text: 'Abilities', link: '/guide/how-it-plays', activeMatch: '^/guide/' },
      { text: 'Server setup', link: '/install', activeMatch: '^/(install|server/)' },
      { text: 'v' + generated.version, link: '/changelog' },
    ],
    sidebar,
    outline: { level: [2, 3], label: 'On this page' },
    search: { provider: 'local' },
    docFooter: { prev: 'Previous', next: 'Next' },
    footer: {
      message: 'Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.',
      copyright: 'A fan-made game mode for Paper servers.',
    },
  },
  vite: {
    define: {
      __PLUGIN_VERSION__: JSON.stringify(generated.version),
      __PLUGIN_SERVER__: JSON.stringify(generated.requirements.server),
      __PLUGIN_JAVA__: JSON.stringify(generated.requirements.java),
      __LATEST_CHANGES__: JSON.stringify(generated.latest),
    },
  },
});
