---
title: Mayor
---

# Mayor

<RoleBox id="mayor" />

The Mayor's vote counts twice. That is all the role does, and it is enough to turn a meeting.

## How to use it

There is nothing to press. Vote at a meeting as everyone does: your vote goes into the tally
as two. A vote to **skip** counts twice as well.

## Good to know

- **Nobody is told whose vote weighed more.** The tally shows totals, and nothing marks a
  vote as the Mayor's: a total that is one more than the players who voted is the only
  trace you leave.
- The line that says how many **did not vote** counts players, not votes.
- With the votes split evenly, the Mayor decides it. Vote last if you want to be sure which
  way it goes.
- A Mayor who is eliminated has no vote, like anyone else.

## Playing against a Mayor

- A crewmate who says they are the Mayor may be an impostor who wants to be left alone.
  There is no way to prove it: the tally hides it.
- An impostor who works out who the Mayor is has a kill worth two votes.

## Settings

```yaml
roles:
  mayor:
    enabled: true
    votes: 2          # what one vote by the Mayor counts for (1 to 5)
```
