# Your own dialogue

Drop any `.txt` files into `config/pronemod/dialogue/` (created by you, next to `pronemod.json`). They load after the
built-in bank, in file-name order, when the game starts or when an operator runs `/prone reload`. The "Your Own
Dialogue" toggle in the Prone settings switches them off.

A file can mix three kinds of rows. `#` starts a note. Fields are split by `|`.

    # a line:   kind | topics | conditions | text
    greet      | hello_pack | time=day weather=rain | Morning, neighbour. Wet enough for you?
    reply      | hello_pack | mood=friendly job=farmer | Morning! The wheat's drinking well.
    # a topic the player can bring up (a * marks an opener a villager may talk past)
    topics greet | hello_pack
    # a random-event scenario: scenario | id | category | mechanic | when | params
    scenario | my_bread | requests | carry | weather=clear | item:bread label:Warm_Loaf say:...

Kinds: `greet`, `antagonize`, `goodbye` (what you say), `reply` (what the villager says back), `refuse`.
Conditions are `key=value` separated by spaces; commas inside a value mean "any of"; `sets=story:name` opens a story.

Anything wrong (a typo'd key, a value that can never be true, a topic with no `topics` row, text over 220 characters,
a bad scenario) is skipped and reported in the log, and by `/prone reload`, with the file name and line number.
A bad row never stops the rest of the file, and a bad file never stops the game.

## Tone tags

`tone=warm,wry` on a row says how the line sounds. It is a description, never a condition: it can't stop a line from
being used. One or two per line. The ten tones: **warm** (kind, glad to see you), **earnest** (plain and sincere),
**playful** (light, teasing, upbeat), **wry** (dry, sarcastic, deadpan), **sly** (scheming, knowing), **gruff**
(grumpy, rough-edged), **proud** (boastful), **anxious** (nervous, hushed), **wistful** (nostalgic, a little sad),
Imported lines never get a tone automatically (a wrong one steers replies the wrong way); the import notes suggest one. **curt** (short, dismissive). A line with no tone is just unrated. Existing lines were tagged by a first pass from
their personality, wit, mood and wording; the rest were read and tagged by hand.

## Condition keys and their values

- `age`: adult, baby
- `awkward`: mild, very
- `biome`: badlands, desert, forest, jungle, mountain, plains, savanna, shore, snow, swamp, taiga
- `callback`: axe, book, bow, bread, cake, diamond, emerald, fish, fishing_rod, flower, golden_apple, hoe, map, pickaxe, potion, shears, sword, torch
- `cause`: monster, player
- `chase`: it, you
- `choice`: a, b
- `dealer`: showman, smooth, twitchy
- `event`: comedy, danger, drama, mystery, nature, requests, trade
- `feel`: shaken, sore, thawing, warm
- `gossip`: threat, hit, rude, kind, apology (what the neighbours told them about you)
- `did`: threat, rude, apology, excuse, kind, food, kept_item (what you just did; for beats)
- `group`: pair, quad, trio
- `held`: axe, bacon, bone_meal, book, bow, bread, burger, cake, chestplate, clay, coal, compass, composter, diamond, dragon_egg, egg, emerald, enchanted_book, ender_pearl, explosive, fish, fishing_rod, flint, flower, gold, golden_apple, hoe, iron, knife, leather, lectern, map, marshmallow, marshmallow_burnt, marshmallow_golden, meat_cooked, meat_raw, milk, none, other, pickaxe, pickaxe_diamond, potion, pumpkin, rotten_flesh, saddle, shears, stick, stone_bricks, sweets, sword, sword_diamond, sword_netherite, torch, wheat, wool
- `history`: first_meeting, heard_bad, heard_good, regular, rude, shopped, witnessed
- `humor`: dry, sincere
- `job`: armorer, butcher, cartographer, cleric, farmer, fisherman, fletcher, leatherworker, librarian, mason, nitwit, none, shady, shepherd, toolsmith, weaponsmith
- `last`: antagonize, greet, none
- `lean`: cool, warm
- `mechanic`: carry, choice, escort, find, supply
- `mood`: annoyed, friendly, furious, neutral
- `near`: golem, zombie
- `outcome`: failed, helped, refused
- `past`: comedy, danger, drama, mystery, nature, requests, trade
- `personality`: chatty, cheerful, grumpy, proud, shy
- `route`: bell_loiterer, bench_warmer, busybody, cat_chaser, crop_counter, curious_wander, dawdler, early_bird, edge_patrol, errand_runner, evening_stroll, fence_inspection, field_check, flower_picker, garden_admirer, golem_fan, gossip_circuit, long_way_home, lost_again, lunch_break, main_road_parade, market_run, morning_rounds, neighbourly_visits, night_owl, pacer, rain_dodger, rain_walker, riverside_walk, shortcut_taker, side_street_shuffle, square_lap, stargazer, sunset_watcher, supply_run, well_visit, window_shopper, workshop_hop
- `scenario`: (any)
- `state`: burning, by_campfire, diamond_armor, hungry, low_health, mounted, no_armor, prone, pumpkin_head, seated, sitting, sneaking, wet
- `time`: day, night
- `weather`: clear, rain, thunder
- open keys (any value; set by your own `sets=` rows): [ask, scenario, story, thread]

## Importing plain sentences

Press **Import Dialogue...** in the Prone settings, or drop a `.txt` onto that screen. Put one sentence per line
(optionally prefixed `greet:`, `antagonize:`, `goodbye:` or `reply:`; the default is a reply) in
`config/pronemod/import/`. Each file becomes `config/pronemod/dialogue/imported_<name>.txt` and the dialogue reloads.

Tags are chosen two ways that have to agree on what a word means:
- **Learned from the built-in bank.** For each tag (`weather=rain`, `held=bread`, `job=farmer`...) the importer counts
  which words appear in its lines far more than by chance. A sentence gets the tag when one of its words belongs to it
  almost exclusively (at least 4 lines, 78% precision, 3x over the tag's base rate). Weaker matches are only noted.
- **A small rule table**, `assets/pronemod/dialogue/import_rules.txt`, for what the bank is too thin to teach.

Mood, wit and personality are weak signals, so they are only suggested in the comment above each row. The closest
existing topic is picked by shared words. Review the comments before keeping a file.

Command line, same code: `java -cp out ImportTool in.txt out.txt lines.txt import_rules.txt [--loose]`
(compile with `javac -d out src/main/java/com/pronemod/dialogue/*.java tools/ImportTool.java`).

## What's still pending (feel), second thoughts (beat) and blanks

A villager remembers, for about two minutes, how the last few things you said landed. The game boils that down to
one tag, `feel=`: **shaken** (after a threat), **sore** (after rudeness), **thawing** (just apologised to) or
**warm** (after a kindness). A reply with `feel=sore` is only used while they're sore, and beats a general answer.
Tones lean the same way without being rules (see Tone tags).

Sometimes a villager adds a second thought after their reply: a `reply` row with the topic `beat`, e.g.
`reply | beat | feel=thawing tone=warm | Thank you. I mean that.` A beat with no `feel=` fits any state.

`{item}` in a line becomes what the player is holding ("diamond sword", "loaf of bread") and `{job}` the villager's
trade. A line using `{item}` must have a `held=` condition naming real items, or it's skipped with a message.

## Excuses and what they were doing

`excuse` is something you can say (greet): an explanation rather than an apology. It takes the edge off a grudge
but doesn't clear it, and it's likelier when they're sore. While a villager is walking one of its routes, the
walk's `route=` tag is true in conversation too, so replies, their reasons for ending a chat (`dismiss`) and your
goodbyes can be about what they were on their way to do ("Go check those fields. Don't let me hold you.").

`tools/BankAudit.java` plays random conversations and reports how repetitive the bank is and which lines are
never said (`java BankAudit 1000 1 1` lists unused lines by topic; `... 2` lists lines that can never come up).

## Gossip, villagers who talk first, and grudges that last

What you do to a villager gets around. Threats, hits, repeated rudeness, apologies and kindness to a friend become
news that neighbours pass along (two hands at most, within a day). Someone who heard it greets you knowing it: a
line with `gossip=threat` is used by a villager who heard you threatened someone, and `{victim}` in the text is
that someone's trade ("Heard you scared our librarian"). Overheard telling uses the topics `gossip_tell` and
`gossip_reply`, where `{name}` is your name.

A villager who likes you (or heard good things) sometimes starts the conversation: topic `approach`. It can open a
story with `sets=story:...` like any reply. There's a setting to turn this off.

A grudge or a fright doesn't vanish when you walk away: the next conversation starts with what's left of it, fading
over a Minecraft day. Beats can answer what you just did with `did=` ("You apologised. I noticed.").

`java DialogueSim --quick` runs just the lint and reachability check in a few seconds (CI runs it on every push).
