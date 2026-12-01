---
title: Sheriff
---

# Sheriff

<RoleBox id="sheriff" />

The Sheriff is a crewmate with the impostor's kill. It is the only way the crew can remove
an impostor without a vote, and a wrong guess costs two lives: the crewmate's and the
Sheriff's own.

## How to use it

The **kill key**: sneak and the swap-hands key (F) together, or `/eliminate`. The target is
the player you are looking at within 3 blocks, in sight. Unlike an impostor, the Sheriff can
aim at **anyone**.

When it does not fire, a line above the hotbar says why: the cooldown that is left, that a
player is in reach but not in sight, or how far away the nearest one is.

## What a shot does

| You shoot | What happens |
|---|---|
| An impostor | They are eliminated |
| The [Jester](/roles/jester) | They are eliminated, and you live |
| A crewmate | **You both** are eliminated, and two bodies are left |
| A crewmate under a [Protector](/roles/protector)'s protection | The crewmate is saved. **You** are eliminated all the same |
| An impostor under a [Protector](/roles/protector)'s protection | Nothing. The shot is spent |

A body is left either way, like after any kill, and nobody is told who fired.

## Good to know

- No shot can be fired in the first minute of a match, the same as for the impostor's kill.
- The cooldown is 45 seconds.
- Whoever the Sheriff shoots is **not announced** as an impostor. The body is found like any
  other.

## Playing against a Sheriff

- As an impostor, being alone with one player is a risk for you too: they may be the one
  with the gun.
- A Sheriff who is sure enough to shoot is sure enough to accuse. Getting them voted out,
  or letting them shoot a crewmate you framed, removes the crew's best weapon.

## Settings

```yaml
roles:
  sheriff:
    enabled: true
    cooldown-seconds: 45
```

Reach and line of sight are the kill's own settings: `kill.range` and
`kill.require-line-of-sight`.
