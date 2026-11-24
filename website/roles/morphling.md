---
title: Morphling
---

# Morphling

<RoleBox id="morphling" />

The Morphling borrows another player's face. For half a minute everyone sees them with that
player's skin and name tag, so a witness names the wrong person.

## How to use it

- Press the **head button** on the tablet and pick a living player, or type
  `/morph <player>`. Sneak + right-click with the tablet in your hand opens the same list.
- Nothing is announced. Press the button again to change back early.
- It is not available in the first 5 minutes of a match, and it rests for 3 minutes after
  each morph.

Only the Morphling can morph. An impostor with another role, or with none, cannot.

## What ends it

The timer, the button, any meeting, being eliminated, or leaving the server.

## Good to know

- **Kills.** The Morphling can kill while disguised.
- **Meetings and votes** always use real names. An emergency meeting called while disguised
  is announced under the Morphling's real name.
- **Voice gives it away.** A proximity voice mod plays the Morphling's real voice and may
  show their real name. The disguise is for staying quiet and being seen at a distance.

## Playing against a Morphling

- **There are two of them.** The player being copied is still walking around. Anyone who
  sees both knows one is the Morphling.
- Ask the player you saw where they were. If they were somewhere else with witnesses, you
  saw the Morphling.

## Settings

```yaml
roles:
  morphling:
    enabled: true

morph:
  unlock-seconds: 300          # not before 5:00
  duration-seconds: 30
  cooldown-seconds: 180        # counted from the end of a morph
  ends-on-kill: false          # true = a kill ends the disguise
```

[Morph](/guide/morph) has what server owners should know about how the disguise works.
