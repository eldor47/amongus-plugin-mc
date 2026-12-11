---
title: Seer
---

# Seer

<RoleBox id="seer" />

The Seer looks into one player and learns the one thing everyone wants to know.

## How to use it

Stand beside a living player, face them, and press **Look** on the tablet (or sneak +
right-click with the tablet in your hand, or `/ability`). You have to be as close as an
impostor is for a kill, 3 blocks, with nothing between you.

A title tells you, and only you:

```
Alex
is not an impostor.
```

or, in red, that they are.

## Feeling a death

Always on, nothing to press: when someone is killed within 40 blocks of you, you alone
feel it, with the direction.

```
You felt a death to the north-west.
```

Never who, and never at a meeting. A body nobody has found yet is still a body you know is
out there: go and look, or call a meeting.

## Good to know

- **Once a match.** Choose who you look at.
- **Nobody else notices.** No message, no sound for the others: the player you looked at
  does not know either.
- A [Traitor](/roles/traitor) who has turned is an impostor. A [Jester](/roles/jester) is
  not: they look like any crewmate.
- Not during a meeting.
- Facing nobody, or somebody too far away, the look is not used up.
- **Knowing is not proving.** The others have only your word, and an impostor can say the
  same about anyone.

## Playing against a Seer

- A kill within 40 blocks of the Seer tells them which way to look. Kill far from the others.
- You cannot tell that you have been looked at. A player who walks up, faces you and stops
  may just have done it.
- A crewmate who is suddenly sure about you, with nothing to show for it, may be the Seer.
  Or may be guessing. Say they are the impostor.

## Settings

```yaml
roles:
  seer:
    enabled: true
    uses: 1                  # looks per match
    cooldown-seconds: 180    # from one look to the next, when uses is more than 1
    sense-range: 40          # a kill this close: you feel which way. 0 = off
```

The reach is `kill.range`, the same as a kill.
