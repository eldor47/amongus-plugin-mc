---
title: Poisoner
---

# Poisoner

<RoleBox id="poisoner" />

The Poisoner's kill does not drop anyone. It poisons them, and they fall 30 seconds later,
wherever they are by then. By the time the body is found, the Poisoner can be at a site with
three witnesses.

## How it works

- **The kill is the usual one:** sneak + swap-hands (F) within 3 blocks of a crewmate you can
  see, or `/eliminate`, on the usual kill cooldown. Every kill a Poisoner makes is a poison;
  there is no instant kill.
- **The victim does not notice the touch.** For the **last 10 seconds** they hear their heart
  beat, and above their hotbar it counts down: "Poisoned. 0:05". They are told they are
  poisoned, never by whom.
- **They fall where they are** when the time is up, and leave a body as after any kill: it can
  be found and reported. You are told "Your poison took ...".
- **A crewmate already poisoned** cannot be poisoned again: the kill key says so and costs
  nothing.
- **The poison works on after you are out.** Voted out or shot by a [Sheriff](/roles/sheriff),
  your victim still falls.

## A meeting does not save them

A meeting called before the time is up seats the poisoned crewmate like everyone else, and a
moment after it opens **they collapse in their seat**. Everyone sees it and is told: "...
collapses in their seat. They were poisoned." The body lies in the meeting room until the
meeting ends. What they carried falls where they stood before the meeting.

So the victim cannot run to the button and accuse you there. What they can do is warn
someone in the last seconds: "I'm poisoned, and the last one near me was ...".

## Against a Protector

A [Protector](/roles/protector)'s protection stops the poison if it is on the crewmate when
you touch them: your kill is spent and nothing happens. A protection cast after the touch
comes too late.

## Playing against a Poisoner

- **The body is not where the killer was.** A crewmate who fell alone, in the open, was
  touched up to 30 seconds earlier, maybe somewhere else.
- **Ask who they were with half a minute before.** The one with the best alibi at the moment
  of death is not cleared.
- **"Collapses in their seat"** at a meeting tells everyone a Poisoner is in the match. Who sat
  beside them before the meeting?
- A crewmate who hears their heart should speak up at once, in chat, while there is time.

## Settings

```yaml
roles:
  poisoner:
    enabled: true
    delay-seconds: 30          # from the touch to the fall
    warning-seconds: 10        # the last seconds in which the victim hears their heart
```

The cooldown between poisons is the ordinary `kill.cooldown-seconds`.
