---
title: Janitor
---

# Janitor

<RoleBox id="janitor" />

The Janitor cleans up after a kill. A body they clean is gone: nobody walks into it, nobody
reports it, and no meeting starts because of it.

## How to use it

- **Sneak and right-click the body.** Without sneaking, a right-click asks whether to report
  the body, as it does for every impostor: Cancel, and nothing happens.
- Or stand within 4 blocks of the body and press the **ability button** on the tablet (or
  sneak + right-click with the tablet in your hand).

The Janitor can clean their own kill straight away. The clean has its own 60 second
cooldown, separate from the kill. After every kill the Janitor is reminded of all this, in
chat and in the middle of the screen.

## What happens to the victim

- The "Alive" count everyone sees does not drop, because it only drops when a body is found
  or a meeting starts.
- At the next meeting, whatever started it, everyone learns who is missing.
- A [Tracker](/roles/tracker) who was following the victim keeps seeing the last place they
  were seen, and is told nothing.

## Playing against a Janitor

- A crewmate who has been quiet for a while may be gone. An emergency meeting shows who is
  missing even when there is no body to find.
- The Janitor has to stand beside the body to clean it. Someone crouching over a spot where
  another player just was is worth remembering.

## Settings

```yaml
roles:
  janitor:
    enabled: true
    cooldown-seconds: 60
```

The reach is `kill.report-range`, the same distance a body can be reported from.
