# Random event checks

## Structure

Event lines: 359 across 84 scenarios in 7 categories.

## Memory

Every category has a line for every outcome and mood a villager can remember it in.

## Cycles

25200 runs: each scenario played through its stages in random situations that fit its 'when'.
Every stage found a line, every line held in its situation, every blank was filled.

## Coverage

Scenarios that fit a situation (biome x weather x time x mood, 198 of them): average 30.9, fewest 12 at badlands/rain/night/annoyed.

Fewest fitting scenarios by biome: {badlands=12, desert=12, forest=13, jungle=12, mountain=14, plains=13, savanna=12, shore=12, snow=15, swamp=12, taiga=15}

Event lines that no cycle picked: 0 of 359 (the general ones in a category that only some situations reach are expected)

## Scenario table

| category | scenario | mechanic | fits | own lines |
|---|---|---|---|---|
| requests | bread_run | carry | 50% | 2 |
| requests | fish_parcel | carry | 24% | 2 |
| requests | cold_remedy | carry | 30% | 2 |
| requests | seed_sack | carry | 22% | 2 |
| requests | sealed_letter | carry | 75% | 2 |
| requests | toy_horse | find | 29% | 2 |
| requests | cat_collar | find | 37% | 2 |
| requests | home_by_dark | escort | 25% | 2 |
| requests | storm_walk | escort | 30% | 2 |
| requests | need_a_light | supply | 25% | 2 |
| requests | blanket_wool | supply | 18% | 2 |
| requests | hungry_hands | supply | 50% | 2 |
| trade | spice_peddler | supply | 17% | 2 |
| trade | fur_trader | supply | 18% | 2 |
| trade | fish_seller | supply | 20% | 2 |
| trade | honey_jar | supply | 10% | 2 |
| trade | rain_hat | supply | 30% | 2 |
| trade | cactus_deal | supply | 12% | 2 |
| trade | wheat_buyer | supply | 21% | 2 |
| trade | coal_buyer | supply | 18% | 2 |
| trade | carrot_price | choice | 66% | 3 |
| trade | cheap_hat | choice | 59% | 3 |
| trade | overpriced_bell | choice | 100% | 3 |
| trade | bargain_boots | choice | 40% | 3 |
| drama | fence_feud | choice | 13% | 3 |
| drama | bell_rota | choice | 66% | 3 |
| drama | borrowed_axe | choice | 41% | 3 |
| drama | wedding_snub | choice | 100% | 3 |
| drama | rumour_about_you | choice | 74% | 3 |
| drama | wheat_boundary | choice | 22% | 3 |
| drama | noisy_neighbour | choice | 33% | 3 |
| drama | shared_well | choice | 40% | 3 |
| drama | stolen_credit | choice | 32% | 3 |
| drama | market_stall | choice | 66% | 3 |
| drama | rooster_dispute | choice | 39% | 3 |
| drama | roof_cat_ruling | choice | 59% | 3 |
| comedy | golem_belief | choice | 66% | 3 |
| comedy | proposal_practice | choice | 75% | 3 |
| comedy | talent_show | supply | 50% | 2 |
| comedy | prankster_confession | choice | 100% | 3 |
| comedy | hat_contest | choice | 40% | 3 |
| comedy | rain_dance | choice | 40% | 3 |
| comedy | snow_sculpture | choice | 25% | 3 |
| comedy | sunburn_pride | choice | 10% | 3 |
| comedy | secret_recipe | supply | 50% | 2 |
| comedy | whisper_day | choice | 75% | 3 |
| comedy | chicken_trial | choice | 27% | 3 |
| comedy | night_karaoke | choice | 33% | 3 |
| mystery | bell_clapper | find | 50% | 2 |
| mystery | rusted_key | find | 37% | 2 |
| mystery | torn_map_page | find | 38% | 2 |
| mystery | humming_shard | find | 25% | 2 |
| mystery | hooded_stranger | choice | 33% | 3 |
| mystery | overnight_shrine | choice | 66% | 3 |
| mystery | wrong_footprints | choice | 66% | 3 |
| mystery | missing_pie | choice | 66% | 3 |
| mystery | whispering_well | choice | 25% | 3 |
| mystery | moved_scarecrow | choice | 28% | 3 |
| mystery | locked_door | choice | 75% | 3 |
| mystery | baker_ghost | choice | 33% | 3 |
| nature | first_snow_cocoa | supply | 12% | 2 |
| nature | dry_well | supply | 7% | 2 |
| nature | mud_boards | supply | 12% | 2 |
| nature | shade_cloth | supply | 7% | 2 |
| nature | lost_lamb | find | 38% | 2 |
| nature | net_float | find | 37% | 2 |
| nature | sun_hat | find | 29% | 2 |
| nature | runaway_kite | find | 29% | 2 |
| nature | snow_joy | choice | 25% | 3 |
| nature | puddle_ruling | choice | 26% | 3 |
| nature | heat_dread | choice | 14% | 3 |
| nature | thunder_nerves | choice | 18% | 3 |
| danger | sick_neighbour | supply | 75% | 2 |
| danger | sore_throat | supply | 75% | 2 |
| danger | gate_torches | supply | 25% | 2 |
| danger | watch_arrows | supply | 75% | 2 |
| danger | zombie_on_path | escort | 25% | 2 |
| danger | scout_scare | escort | 50% | 2 |
| danger | zombie_sighting | choice | 33% | 3 |
| danger | pillager_scout | choice | 66% | 3 |
| danger | creeper_hole | choice | 66% | 3 |
| danger | lightning_fire | choice | 18% | 3 |
| danger | wolf_howls | choice | 14% | 3 |
| danger | bridge_unsafe | choice | 100% | 3 |

## Category chains

- requests: 34 chain lines {ev_hint=2, ev_late=3, ev_no=3, ev_nudge=5, ev_wait=3, ev_yes=10} + 8 remembered
- trade: 25 chain lines {ev_after=6, ev_late=3, ev_no=3, ev_nudge=3, ev_wait=2, ev_yes=3} + 5 remembered
- drama: 20 chain lines {ev_after=8, ev_late=3, ev_wait=3} + 6 remembered
- comedy: 28 chain lines {ev_after=8, ev_late=3, ev_no=2, ev_nudge=2, ev_wait=3, ev_yes=2} + 8 remembered
- mystery: 28 chain lines {ev_after=8, ev_hint=2, ev_late=3, ev_no=2, ev_nudge=2, ev_wait=2, ev_yes=3} + 6 remembered
- nature: 29 chain lines {ev_after=8, ev_hint=2, ev_late=3, ev_no=2, ev_nudge=2, ev_wait=2, ev_yes=4} + 6 remembered
- danger: 28 chain lines {ev_after=8, ev_late=3, ev_no=2, ev_nudge=2, ev_wait=2, ev_yes=5} + 6 remembered
