# Villager dialogue simulation report

Lines: 1303 (1129 villager replies, 154 player lines, 20 refusals)

## Lint

No problems: every tag is one the game produces, every topic exists.

## Reachability

Every reply can come up: for each one, a situation built from its own tags puts it in the picker's options for at least one thing you can say.

## Tuning loop

1000 generations, 8 settings each, 400 exchanges per setting per generation (3200000 exchanges total), 308s.

```
gen    1  leader: this gen 0.5441, avg 0.5441 over   1 gens | contextChance=0.78 specificityBias=0.76 temperature=10.83 window=5 minOptions=8 recentPenalty=0.057
gen   50  leader: this gen 0.5749, avg 0.5774 over   6 gens | contextChance=0.65 specificityBias=1.03 temperature=9.92 window=5 minOptions=5 recentPenalty=0.092
gen  100  leader: this gen 0.5607, avg 0.5616 over   3 gens | contextChance=0.67 specificityBias=0.58 temperature=20.00 window=7 minOptions=8 recentPenalty=0.101
gen  150  leader: this gen 0.5675, avg 0.5699 over   2 gens | contextChance=0.72 specificityBias=0.34 temperature=15.08 window=6 minOptions=7 recentPenalty=0.015
gen  200  leader: this gen 0.5757, avg 0.5757 over   1 gens | contextChance=0.68 specificityBias=0.53 temperature=20.00 window=6 minOptions=5 recentPenalty=0.117
gen  250  leader: this gen 0.5866, avg 0.5866 over   1 gens | contextChance=0.69 specificityBias=1.73 temperature=8.22 window=5 minOptions=6 recentPenalty=0.119
gen  300  leader: this gen 0.5807, avg 0.5807 over   1 gens | contextChance=0.68 specificityBias=0.32 temperature=19.30 window=4 minOptions=7 recentPenalty=0.167
gen  350  leader: this gen 0.5257, avg 0.5626 over   4 gens | contextChance=0.62 specificityBias=0.13 temperature=9.77 window=7 minOptions=7 recentPenalty=0.164
gen  400  leader: this gen 0.5815, avg 0.5815 over   1 gens | contextChance=0.67 specificityBias=0.00 temperature=20.00 window=6 minOptions=7 recentPenalty=0.084
gen  450  leader: this gen 0.5862, avg 0.5862 over   1 gens | contextChance=0.68 specificityBias=0.23 temperature=7.10 window=7 minOptions=5 recentPenalty=0.163
gen  500  leader: this gen 0.5623, avg 0.5623 over   1 gens | contextChance=0.65 specificityBias=0.46 temperature=10.94 window=4 minOptions=6 recentPenalty=0.126
gen  550  leader: this gen 0.5751, avg 0.5837 over   2 gens | contextChance=0.63 specificityBias=0.00 temperature=18.05 window=5 minOptions=5 recentPenalty=0.064
gen  600  leader: this gen 0.5682, avg 0.5682 over   1 gens | contextChance=0.64 specificityBias=0.36 temperature=14.23 window=5 minOptions=1 recentPenalty=0.134
gen  650  leader: this gen 0.5264, avg 0.5530 over   3 gens | contextChance=0.63 specificityBias=1.06 temperature=17.97 window=6 minOptions=2 recentPenalty=0.197
gen  700  leader: this gen 0.5719, avg 0.5797 over   2 gens | contextChance=0.68 specificityBias=0.38 temperature=20.00 window=6 minOptions=2 recentPenalty=0.085
gen  750  leader: this gen 0.5655, avg 0.5686 over   3 gens | contextChance=0.65 specificityBias=0.28 temperature=15.30 window=6 minOptions=3 recentPenalty=0.087
gen  800  leader: this gen 0.5769, avg 0.5769 over   1 gens | contextChance=0.68 specificityBias=0.15 temperature=13.86 window=6 minOptions=2 recentPenalty=0.072
gen  850  leader: this gen 0.5459, avg 0.5715 over   3 gens | contextChance=0.67 specificityBias=0.31 temperature=12.77 window=5 minOptions=2 recentPenalty=0.111
gen  900  leader: this gen 0.4560, avg 0.5132 over   2 gens | contextChance=0.66 specificityBias=0.00 temperature=9.81 window=5 minOptions=3 recentPenalty=0.122
gen  950  leader: this gen 0.5681, avg 0.5681 over   1 gens | contextChance=0.64 specificityBias=0.08 temperature=11.52 window=5 minOptions=1 recentPenalty=0.104
gen 1000  leader: this gen 0.6080, avg 0.6080 over   1 gens | contextChance=0.61 specificityBias=0.36 temperature=14.41 window=6 minOptions=1 recentPenalty=0.168
```

Final round: the leader every 25 generations, the last population and the old hand-set defaults, all on the same 30,000 fresh exchanges. Top 10:

```
0.7152  situation 62%  top tier 63%  choices 7.9  | contextChance=0.63 specificityBias=0.00 temperature=18.05 window=5 minOptions=5 recentPenalty=0.064
0.7145  situation 64%  top tier 63%  choices 8.0  | contextChance=0.62 specificityBias=0.13 temperature=9.77 window=7 minOptions=7 recentPenalty=0.164
0.7135  situation 63%  top tier 63%  choices 8.0  | contextChance=0.63 specificityBias=0.10 temperature=14.86 window=6 minOptions=2 recentPenalty=0.115
0.7126  situation 64%  top tier 63%  choices 7.9  | contextChance=0.63 specificityBias=0.43 temperature=13.67 window=6 minOptions=1 recentPenalty=0.155
0.7124  situation 64%  top tier 64%  choices 7.9  | contextChance=0.65 specificityBias=0.29 temperature=14.22 window=6 minOptions=1 recentPenalty=0.139
0.7122  situation 64%  top tier 64%  choices 7.9  | contextChance=0.65 specificityBias=0.35 temperature=13.99 window=6 minOptions=1 recentPenalty=0.155
0.7119  situation 64%  top tier 64%  choices 7.9  | contextChance=0.64 specificityBias=0.08 temperature=11.52 window=5 minOptions=1 recentPenalty=0.104
0.7115  situation 64%  top tier 64%  choices 7.9  | contextChance=0.65 specificityBias=0.13 temperature=13.43 window=7 minOptions=5 recentPenalty=0.091
0.7113  situation 65%  top tier 64%  choices 7.9  | contextChance=0.66 specificityBias=0.00 temperature=9.81 window=5 minOptions=3 recentPenalty=0.122
0.7112  situation 65%  top tier 64%  choices 7.9  | contextChance=0.64 specificityBias=0.36 temperature=14.23 window=5 minOptions=1 recentPenalty=0.134
```

Winner: `contextChance=0.63 specificityBias=0.00 temperature=18.05 window=5 minOptions=5 recentPenalty=0.064`

## Validation: 200,000 exchanges (20,000 villagers x 10)

| | old picker | new picker |
|---|---|---|
| Urgent things answered urgently | 100.0% | 100.0% |
| Specific remarks answered exactly (when possible) | 100.0% | 100.0% |
| Reply mentions your situation (when one could) | 79.9% | 62.6% |
| Your line mentions your situation (when one could) | 62.7% | 60.9% |
| Reply is from the top-scoring tier | 69.1% | 62.9% |
| Job-specific reply (when one could) | 17.6% | 25.9% |
| Villager repeats one of its last 8 lines (when it had a fresh one) | 0.1% | 0.7% |
| Lines realistically in play per reply (effective choices) | 5.7 | 7.9 |
| You repeat one of your last 8 lines | 0.1% | 0.7% |
| Villager replies ever said | 97.6% | 98.7% |
| Player lines ever said | 100.0% | 100.0% |
| Evenness of replies (entropy, 1 = perfectly even) | 82.6% | 84.8% |
| Fitness | 0.6418 | 0.7227 |

## Most-said replies (new picker)

- 1.20%  I'm not talking! I'm RUNNING!
- 1.17%  Help! Someone! The rude one is back!
- 1.17%  I can hear you following me!
- 1.17%  Help! It's the one who insults everybody!
- 1.17%  I'm not stopping until you're gone!
- 1.16%  Keep away from my house! And my family! And my house!
- 1.16%  No no no no NO.
- 1.16%  Not you! Anyone but you!
- 1.15%  I'd rather face a creeper!
- 1.15%  Stay away! STAY AWAY!

## Never said in 200,000 exchanges

- line 537: reply | [hello] | {mood=[friendly], held=[marshmallow_golden]} | Is that for me? It's for me, isn't it.
- line 576: reply | [hello] | {mood=[friendly], held=[bread]} | Fresh bread! The farmer will be proud.
- line 594: reply | [hello] | {mood=[friendly, neutral], held=[hoe], job=[farmer]} | Ah, a hoe! Do you want to help with the wheat? You don't. Nobody does.
- line 597: reply | [hello] | {mood=[friendly, neutral], held=[potion], job=[cleric]} | A potion! Brewed it yourself? Hrmm. Respectable.
- line 920: reply | [hello, business] | {mood=[friendly, neutral], held=[bread], job=[nitwit]} | Bread! Is that for me? It's for me. I've decided.
- line 954: reply | [hello, business] | {mood=[friendly, neutral], held=[iron], job=[armorer]} | Is that iron? Hand it here, I'll make something worth wearing.
- line 955: reply | [hello, business] | {mood=[friendly, neutral], held=[chestplate], job=[armorer]} | Fine chestplate. Not mine, I can tell. The rivets are crooked.
- line 1058: reply | [hello, business] | {mood=[friendly, neutral], held=[rotten_flesh], job=[cleric]} | Ah, rotten flesh. You understand me.
- line 1060: reply | [hello, business] | {mood=[friendly, neutral], held=[ender_pearl], job=[cleric]} | An ender pearl... You've been staring at endermen, haven't you?
- line 1093: reply | [hello, business] | {mood=[friendly, neutral], held=[wheat], job=[farmer]} | Now that's good wheat. You grow that yourself?
- line 1164: reply | [hello, business] | {mood=[friendly, neutral], held=[bow], job=[fletcher]} | A bow! A person of taste, finally.
- line 1233: reply | [hello, business] | {mood=[friendly, neutral], held=[book], job=[librarian]} | Oh, a book! A fellow reader. Finally.
- line 1236: reply | [hello, business] | {mood=[friendly, neutral], held=[enchanted_book], job=[librarian]} | An enchanted book! Is it Mending? Please say it's Mending.
- line 1237: reply | [hello, business] | {mood=[friendly, neutral], held=[enchanted_book], job=[librarian]} | Ooh. Don't wave that around, the magic leaks.
- line 1272: reply | [hello, business] | {mood=[friendly, neutral], held=[stone_bricks], job=[mason]} | Stone bricks. Now that's a person with standards.


## Sample conversations (tuned defaults)

### Librarian, neutral, you're holding a book (6 greets)

- **You:** I like your eyebrow. Singular.  
  **Them:** Hrmm. Are you buttering me up for a discount?
- **You:** Beautiful day, isn't it?  
  **Them:** Hrmm. Sun's out. Creepers are hiding. Good day all round.
- **You:** Beautiful day, isn't it?  
  **Them:** Hrmm. Sunny. It does that.
- **You:** Hey! Long time no see.  
  **Them:** Is that a book? Let me see. ...It's blank. Disappointing.
- **You:** Greetings, good villager.  
  **Them:** Hello there! I've catalogued every book in the village. All four of them.
- **You:** You're looking well. Very... green.  
  **Them:** Thanks. I suppose.

### Weaponsmith, friendly, you're holding a diamond sword (3 greets, 3 insults)

- **You:** Fine weather we're having.  
  **Them:** Beautiful! The crops love it. I love it.
- **You:** Hey, how's it going?  
  **Them:** Sharp. Always sharp.
- **You:** Beautiful day, isn't it?  
  **Them:** Perfect day for... standing around, mostly.
- **You:** Nervous yet?  
  **Them:** I thought we had something special!
- **You:** What are you looking at?  
  **Them:** Expecting trouble? Or bringing it?
- **You:** What's that smell? Oh. It's you.  
  **Them:** That's just the farm. Mostly.

### Nitwit, annoyed, nothing in hand (6 insults)

- **You:** I'd sleep with one eye open if I were you.  
  **Them:** Go ahead. The golem's been bored.
- **You:** Hrmm. That's the whole thought, isn't it?  
  **Them:** Bright idea: leave.
- **You:** Ever had an idea? Just one?  
  **Them:** Hrmm? Hello? ...Oh, that was rude, wasn't it.
- **You:** Hrmm. Hrmm. That's you. That's all you say.  
  **Them:** HRMM. That one means "get lost".
- **You:** What's that smell? Oh. It's you.  
  **Them:** Smell this: goodbye.
- **You:** You look like a potato that learned to stand.  
  **Them:** Golem! Someone's being ugly at me! Uglier than usual!

### Fisherman, neutral, raining, you're soaked (6 greets)

- **You:** Bit wet today, huh?  
  **Them:** Wet. Very wet. Thank you for noticing.
- **You:** Morning! Or evening. Whatever it is.  
  **Them:** Wet enough for you? Hrmm.
- **You:** Some rain we're having.  
  **Them:** You need a towel. Hrmm. I have a sheep. Same idea.
- **You:** I'm soaked through. Got a towel?  
  **Them:** Wet, gray, and slippery. Like a squid.
- **You:** Good day for ducks, eh?  
  **Them:** Wet, gray, and slippery. Like a squid.
- **You:** Think it'll ever stop raining?  
  **Them:** Hrmm. My roof leaks, if you must know.

### Farmer, furious (4 of anything)

- **You:** How's village life treating you?  
  **Them:** Help! It's the one who insults everybody!
- **You:** Beautiful day, isn't it?  
  **Them:** Not you! Anyone but you!
- **You:** Your walls wouldn't stop a slow zombie.  
  **Them:** I'm not stopping until you're gone!
- **You:** This village is a dump.  
  **Them:** Keep away from my house! And my family! And my house!

