// The facts each role's page and card show. The long text is in roles/<id>.md.
// item is the Minecraft item that stands for the role: its texture is public/items/<item>.png.
// Numbers here are the defaults in config.yml; the setting that changes each one is named beside it.

export const SIDES = {
  impostor: { label: 'Impostor', color: 'red' },
  crew: { label: 'Crew', color: 'aqua' },
  alone: { label: 'On nobody\'s side', color: 'gold' },
};

export const ROLES = [
  {
    id: 'janitor', name: 'Janitor', side: 'impostor', item: 'brush',
    tagline: 'Makes a body disappear, so nobody can find or report it.',
    facts: [
      ['Use', 'Sneak + right-click a body, or the tablet\'s ability button beside one'],
      ['Cooldown', '60 seconds between cleans'],
      ['Reach', '4 blocks, the same as a report'],
      ['Setting', 'roles.janitor'],
    ],
  },
  {
    id: 'sniper', name: 'Sniper', side: 'impostor', item: 'crossbow',
    tagline: 'A crossbow that kills a crewmate at any distance, and the one behind them.',
    facts: [
      ['Use', 'Fire the crossbow in your inventory'],
      ['Cooldown', '60 seconds after a shot, hit or miss'],
      ['Range', 'As far as the bolt flies'],
      ['Setting', 'roles.sniper'],
    ],
  },
  {
    id: 'wraith', name: 'Wraith', side: 'impostor', item: 'phantom_membrane',
    tagline: 'Leaves their body standing and walks unseen for a few seconds.',
    facts: [
      ['Use', 'The tablet\'s ability button'],
      ['Lasts', '20 seconds, within 40 blocks of the body'],
      ['Cooldown', '2 minutes, counted from the return'],
      ['Setting', 'roles.wraith'],
    ],
  },
  {
    id: 'morphling', name: 'Morphling', side: 'impostor', item: 'name_tag',
    tagline: 'Wears another player\'s skin and name for a while.',
    facts: [
      ['Use', 'The head button on the tablet, or /morph'],
      ['Lasts', '30 seconds'],
      ['Cooldown', '3 minutes; not before minute 5'],
      ['Setting', 'roles.morphling, morph'],
    ],
  },
  {
    id: 'underdog', name: 'Underdog', side: 'impostor', item: 'clock',
    tagline: 'Kills much faster once they are the last impostor alive.',
    facts: [
      ['Use', 'Nothing to press'],
      ['Kill cooldown', '20 seconds instead of 45, as the last impostor'],
      ['Dealt', 'Only in a match with two or more impostors'],
      ['Setting', 'roles.underdog'],
    ],
  },
  {
    id: 'poisoner', name: 'Poisoner', side: 'impostor', item: 'spider_eye',
    tagline: 'Their kill poisons: the victim falls half a minute later, wherever they are.',
    facts: [
      ['Use', 'The ordinary kill: sneak + F, or /eliminate'],
      ['Falls', '30 seconds after the touch; a meeting does not save them'],
      ['Warning', 'The victim hears their heart for the last 10 seconds'],
      ['Setting', 'roles.poisoner'],
    ],
  },
  {
    id: 'traitor', name: 'Traitor', side: 'impostor', item: 'fermented_spider_eye',
    tagline: 'A crewmate who turns when the impostors are out too early.',
    facts: [
      ['Use', 'Nothing to press: it happens to you'],
      ['When', 'No impostor left before minute 25, with 4 or more crew alive'],
      ['How often', 'Once per match'],
      ['Setting', 'roles.traitor'],
    ],
  },
  {
    id: 'protector', name: 'Protector', side: 'crew', item: 'totem_of_undying',
    tagline: 'A guardian angel: the next kill aimed at the player they pick fails. Still there after death.',
    facts: [
      ['Use', 'The tablet\'s ability button; /ability once eliminated'],
      ['Lasts', '5 minutes, or until it stops a kill'],
      ['Cooldown', '60 seconds'],
      ['Dealt', 'In every match'],
      ['Setting', 'roles.protector'],
    ],
  },
  {
    id: 'sheriff', name: 'Sheriff', side: 'crew', item: 'nether_star',
    tagline: 'Can kill. Shoot an impostor and they die; shoot a crewmate and you both do.',
    facts: [
      ['Use', 'The kill key: sneak + swap-hands (F), or /eliminate'],
      ['Cooldown', '45 seconds'],
      ['Reach', '3 blocks, in sight'],
      ['Setting', 'roles.sheriff'],
    ],
  },
  {
    id: 'tracker', name: 'Tracker', side: 'crew', item: 'compass',
    tagline: 'An arrow at the top of the screen that points to one player.',
    facts: [
      ['Use', 'The tablet\'s ability button, then a head'],
      ['Updates', 'Every 5 seconds'],
      ['Switching', 'Another player after 60 seconds'],
      ['Setting', 'roles.tracker'],
    ],
  },
  {
    id: 'mayor', name: 'Mayor', side: 'crew', item: 'golden_helmet',
    tagline: 'Their vote counts twice at every meeting, and nobody is told whose it was.',
    facts: [
      ['Use', 'Nothing to press: vote as everyone does'],
      ['Counts for', '2 votes, a skip too'],
      ['Shown', 'In the totals only, never as the Mayor\'s'],
      ['Setting', 'roles.mayor'],
    ],
  },
  {
    id: 'engineer', name: 'Engineer', side: 'crew', item: 'iron_pickaxe',
    tagline: 'Ends the sabotage that is running, from wherever they are.',
    facts: [
      ['Use', 'The tablet\'s Fix button'],
      ['How often', '2 fixes a match'],
      ['Cooldown', '2 minutes between fixes'],
      ['Setting', 'roles.engineer'],
    ],
  },
  {
    id: 'seer', name: 'Seer', side: 'crew', item: 'ender_eye',
    tagline: 'Looks into one player and learns whether they are an impostor.',
    facts: [
      ['Use', 'Face a player beside you and press the tablet\'s Look button'],
      ['How often', 'Once a match'],
      ['Reach', '3 blocks, in sight'],
      ['Always on', 'Feels any kill within 40 blocks, and which way'],
      ['Setting', 'roles.seer'],
    ],
  },
  {
    id: 'jester', name: 'Jester', side: 'alone', item: 'bell',
    tagline: 'Looks like a crewmate. Wins alone by getting voted out.',
    facts: [
      ['Use', 'Nothing to press: get yourself suspected'],
      ['Wins', 'When the crew votes them out, which ends the match'],
      ['Dealt', 'With 7 or more players'],
      ['Setting', 'roles.jester'],
    ],
  },
];

export const role = id => ROLES.find(entry => entry.id === id);
