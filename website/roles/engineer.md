---
title: Engineer
---

# Engineer

<RoleBox id="engineer" />

The Engineer ends a sabotage from wherever they are, without a meeting.

## How to use it

While a sabotage is running, press **Fix** on the tablet (or sneak + right-click with the
tablet in your hand, or `/ability`). The sabotage ends at once, the way a meeting would end
it: the dark lifts, the earthquake stops, the crew's progress is no longer jammed.

Everyone is told that it happened:

```
An engineer fixed the sabotage: Blackout.
```

Not who did it.

## Good to know

- **Two fixes a match**, with two minutes between them. The button says how many are left.
- It only works while a sabotage is running, and not during a meeting (a meeting ends the
  sabotage anyway).
- A fix that finds nothing to end is not used up.
- It ends what a meeting would end. Junk left at a site by a clean-up sabotage is cleared by
  hand, as before.

## Playing against an Engineer

- A sabotage that ends early, with that line in chat, tells you an Engineer is in the match.
  It does not tell you who.
- The Engineer has two fixes. A third sabotage, or two close together, cannot be stopped:
  the second fix is not ready for two minutes.

## Settings

```yaml
roles:
  engineer:
    enabled: true
    uses: 2                  # fixes per match
    cooldown-seconds: 120    # from one fix to the next
```
