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
```

The reach is `kill.range`, the same as a kill.
