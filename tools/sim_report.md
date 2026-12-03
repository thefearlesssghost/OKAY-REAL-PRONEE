# Villager dialogue simulation report

Lines: 1555 (1299 villager replies, 236 player lines, 20 refusals)

## Lint

No problems: every tag is one the game produces, every topic exists.

## Reachability

Every reply can come up: for each one, a situation built from its own tags puts it in the picker's options for at least one thing you can say.

## Tuning loop

100 generations, 8 settings each, 400 exchanges per setting per generation (320000 exchanges total), 44s.

```
gen    1  leader: this gen 0.5368, avg 0.5368 over   1 gens | contextChance=0.63 specificityBias=0.00 temperature=18.05 window=5 minOptions=5 recentPenalty=0.064
gen   50  leader: this gen 0.5478, avg 0.5506 over   2 gens | contextChance=0.69 specificityBias=0.51 temperature=20.00 window=6 minOptions=4 recentPenalty=0.061
gen  100  leader: this gen 0.5156, avg 0.5407 over   2 gens | contextChance=0.69 specificityBias=0.62 temperature=16.46 window=6 minOptions=3 recentPenalty=0.109
```

Final round: the leader every 25 generations, the last population and the old hand-set defaults, all on the same 30,000 fresh exchanges. Top 10:

```
0.7039  situation 63%  top tier 62%  choices 8.0  | contextChance=0.63 specificityBias=0.00 temperature=18.05 window=5 minOptions=5 recentPenalty=0.064
0.7026  situation 65%  top tier 63%  choices 8.0  | contextChance=0.64 specificityBias=0.50 temperature=14.72 window=7 minOptions=3 recentPenalty=0.151
0.7015  situation 64%  top tier 63%  choices 7.9  | contextChance=0.63 specificityBias=0.48 temperature=15.93 window=7 minOptions=3 recentPenalty=0.139
0.6982  situation 66%  top tier 63%  choices 7.9  | contextChance=0.67 specificityBias=0.60 temperature=15.53 window=6 minOptions=3 recentPenalty=0.116
0.6970  situation 66%  top tier 64%  choices 7.8  | contextChance=0.69 specificityBias=0.62 temperature=16.46 window=6 minOptions=3 recentPenalty=0.109
0.6970  situation 66%  top tier 64%  choices 7.8  | contextChance=0.69 specificityBias=0.62 temperature=16.46 window=6 minOptions=3 recentPenalty=0.109
0.6969  situation 66%  top tier 64%  choices 7.7  | contextChance=0.69 specificityBias=0.61 temperature=17.78 window=5 minOptions=4 recentPenalty=0.121
0.6943  situation 68%  top tier 65%  choices 7.7  | contextChance=0.74 specificityBias=0.20 temperature=8.40 window=6 minOptions=2 recentPenalty=0.015
0.6920  situation 66%  top tier 64%  choices 7.7  | contextChance=0.69 specificityBias=0.51 temperature=20.00 window=6 minOptions=4 recentPenalty=0.061
0.6889  situation 68%  top tier 66%  choices 7.6  | contextChance=0.77 specificityBias=0.01 temperature=9.05 window=6 minOptions=2 recentPenalty=0.015
```

Winner: `contextChance=0.63 specificityBias=0.00 temperature=18.05 window=5 minOptions=5 recentPenalty=0.064`

## Validation: 200,000 exchanges (20,000 villagers x 10)

| | old picker | new picker |
|---|---|---|
| Urgent things answered urgently | 100.0% | 100.0% |
| Specific remarks answered exactly (when possible) | 100.0% | 100.0% |
| Reply mentions your situation (when one could) | 80.9% | 63.6% |
| Your line mentions your situation (when one could) | 62.5% | 60.8% |
| Reply is from the top-scoring tier | 67.6% | 62.7% |
| Job-specific reply (when one could) | 17.7% | 23.7% |
| Villager repeats one of its last 8 lines (when it had a fresh one) | 0.1% | 0.7% |
| Lines realistically in play per reply (effective choices) | 5.6 | 7.9 |
| You repeat one of your last 8 lines | 0.1% | 0.7% |
| Villager replies ever said | 90.4% | 98.5% |
| Player lines ever said | 95.8% | 100.0% |
| Evenness of replies (entropy, 1 = perfectly even) | 80.5% | 82.1% |
| Follow-up answered the question you asked | 100.0% | 100.0% |
| Fitness | 0.6256 | 0.7204 |

## Conversations (new picker)

- 31071 conversations, 3.3 exchanges each on average
- ended by you saying goodbye: 9221; ended by the villager: 21850
- exchanges with a furious villager (they just run, no conversation): 29264
- stories told: 3572; follow-up questions asked: 4533
- presses while a villager was ignoring you: 30698

## Most-said replies (new picker)

- 3.42%  Talk to the golem.
- 3.38%  La la la. Hrmm. La la.
- 3.35%  I'm not listening.
- 2.49%  Hrmm! Conversation over.
- 2.48%  That's it. I'm not talking to you anymore.
- 2.46%  Enough. Leave me alone.
- 2.12%  I'm not talking to you! ...For one minute.
- 1.16%  I said goodbye already.
- 1.15%  Not now.
- 1.14%  Hrmm. Later. Busy.

## Never said in 200,000 exchanges

- line 543: reply | [hello] | {mood=[friendly], held=[marshmallow_golden]} | Is that for me? It's for me, isn't it.
- line 591: reply | [hello] | {mood=[friendly, neutral], held=[book], job=[librarian]} | Ooh! Let me see the cover. Is it a good one?
- line 603: reply | [hello] | {mood=[friendly, neutral], held=[potion], job=[cleric]} | A potion! Brewed it yourself? Hrmm. Respectable.
- line 643: reply | [hello, jab] | {held=[sword], state=[wet]} | You look like a drowned rat. A drowned rat with a sword.
- line 924: reply | [hello, business] | {mood=[friendly, neutral], held=[stick], job=[nitwit]} | A stick! I have one too! We're stick friends now!
- line 925: reply | [hello, business] | {mood=[friendly, neutral], held=[stick], job=[nitwit]} | Ooh, is that your best stick? Mine's better. Probably.
- line 959: reply | [hello, business] | {mood=[friendly, neutral], held=[iron], job=[armorer]} | Iron! Now you're speaking my language.
- line 961: reply | [hello, business] | {mood=[friendly, neutral], held=[chestplate], job=[armorer]} | Fine chestplate. Not mine, I can tell. The rivets are crooked.
- line 994: reply | [hello, business] | {mood=[friendly, neutral], held=[meat_raw], job=[butcher]} | Raw? You're carrying it raw? Give it here, I'll cook it proper.
- line 996: reply | [hello, business] | {mood=[friendly, neutral], held=[coal], job=[butcher]} | Coal! Bless you. The smoker's been starving.
- line 1029: reply | [hello, business] | {mood=[friendly, neutral], held=[map], job=[cartographer]} | A map! Let me see. ...Hrm. Your scale is all wrong.
- line 1031: reply | [hello, business] | {mood=[friendly, neutral], held=[compass], job=[cartographer]} | A compass! Points home, you know. Or to wherever home thinks it is.
- line 1170: reply | [hello, business] | {mood=[friendly, neutral], held=[bow], job=[fletcher]} | A bow! A person of taste, finally.
- line 1204: reply | [hello, business] | {mood=[friendly, neutral], held=[leather], job=[leatherworker]} | Ooh, good hide. Who's the cow? Never mind. Don't tell me.
- line 1243: reply | [hello, business] | {mood=[friendly, neutral], held=[enchanted_book], job=[librarian]} | Ooh. Don't wave that around, the magic leaks.
- line 1277: reply | [hello, business] | {mood=[friendly, neutral], held=[clay], job=[mason]} | Ah, clay. Soft now. Not for long.
- line 1311: reply | [hello, business] | {mood=[friendly, neutral], held=[shears], job=[shepherd]} | Shears! Careful where you point those. The sheep are watching.
- line 1312: reply | [hello, business] | {mood=[friendly, neutral], held=[shears], job=[shepherd]} | A fellow shearer! Gentle with them, mind.
- line 1348: reply | [hello, business] | {mood=[friendly, neutral], held=[pickaxe_diamond], job=[toolsmith]} | A diamond pick! Look at you. Don't drop it in lava.
- line 1383: reply | [hello, business] | {mood=[friendly, neutral], held=[sword_diamond], job=[weaponsmith]} | Now that's a blade. Where'd you get it? It wasn't from me, and I'm offended.
