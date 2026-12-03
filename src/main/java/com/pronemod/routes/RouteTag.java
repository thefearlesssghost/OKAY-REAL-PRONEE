package com.pronemod.routes;

import java.util.Set;

/**
 * The kinds of walk a villager can take. Each villager carries three of these for life (picked from its UUID,
 * leaning on its job and personality, like its personality is), and when it's free it walks one that suits the
 * time of day and the weather. A tag is a list of stops, a pace, how long they linger at each stop, and a few
 * habits: whether they stick to the main road or the side streets, mind the rain, bring a friend, or get
 * distracted by you.
 */
public enum RouteTag {
    //                 name                    stops                                                     times          pace   linger roads      rain    social curious break aggressive jobs / personalities
    CURIOUS_WANDER("Curious Wander", s(Stop.WANDER, Stop.WANDER, Stop.WANDER), T.DAY, 0.40F, 60, Road.ANY, Rain.ANY, 0.2F, true, false, false, j(), p("chatty", "cheerful")),
    EVENING_STROLL("Evening Stroll", s(Stop.OUTSKIRTS, Stop.MAIN_ROAD, Stop.BELL), T.EVENING, 0.34F, 80, Road.MAIN, Rain.AVOID, 0.5F, false, false, true, j(), p()),
    MORNING_ROUNDS("Morning Rounds", s(Stop.WORK, Stop.BELL, Stop.HOME), T.MORNING, 0.42F, 40, Road.MAIN, Rain.ANY, 0.0F, false, false, false, j(), p("proud")),
    MARKET_RUN("Market Run", s(Stop.BELL, Stop.WORKSHOP, Stop.WORKSHOP), T.MORNING | T.MIDDAY, 0.46F, 50, Road.MAIN, Rain.ANY, 0.2F, false, true, false, j("butcher", "farmer", "fisherman", "shepherd"), p()),
    WELL_VISIT("Well Visit", s(Stop.BELL, Stop.WATER), T.DAY, 0.38F, 120, Road.ANY, Rain.ANY, 0.3F, false, false, false, j(), p()),
    GOSSIP_CIRCUIT("Gossip Circuit", s(Stop.NEIGHBOR_HOME, Stop.NEIGHBOR_HOME, Stop.NEIGHBOR_HOME), T.DAY, 0.40F, 70, Road.ANY, Rain.AVOID, 0.6F, true, false, false, j(), p("chatty")),
    LONG_WAY_HOME("The Long Way Home", s(Stop.OUTSKIRTS, Stop.MAIN_ROAD, Stop.HOME), T.EVENING, 0.36F, 30, Road.MAIN, Rain.ANY, 0.3F, false, false, true, j(), p()),
    FIELD_CHECK("Field Check", s(Stop.FARM, Stop.FARM), T.MORNING | T.AFTERNOON, 0.40F, 100, Road.ANY, Rain.ANY, 0.0F, false, true, false, j("farmer"), p()),
    FENCE_INSPECTION("Fence Inspection", s(Stop.OUTSKIRTS, Stop.OUTSKIRTS, Stop.OUTSKIRTS), T.DAY, 0.40F, 60, Road.ANY, Rain.ANY, 0.0F, false, false, false, j("toolsmith", "mason"), p("grumpy", "proud")),
    GARDEN_ADMIRER("Garden Admirer", s(Stop.FLOWERS, Stop.FLOWERS), T.DAY, 0.32F, 140, Road.SIDE, Rain.AVOID, 0.2F, false, false, false, j(), p("cheerful", "shy")),
    SUNSET_WATCHER("Sunset Watcher", s(Stop.OUTSKIRTS), T.EVENING, 0.32F, 400, Road.ANY, Rain.AVOID, 0.4F, false, false, true, j(), p("shy", "cheerful")),
    BELL_LOITERER("Bell Loiterer", s(Stop.BELL), T.MIDDAY | T.AFTERNOON, 0.36F, 300, Road.MAIN, Rain.ANY, 0.5F, true, false, false, j("nitwit", "none"), p()),
    ERRAND_RUNNER("Errand Runner", s(Stop.WORKSHOP, Stop.WORKSHOP, Stop.WORKSHOP), T.DAY, 0.50F, 25, Road.ANY, Rain.ANY, 0.0F, false, true, false, j(), p()),
    WINDOW_SHOPPER("Window Shopper", s(Stop.WORKSHOP, Stop.WORKSHOP, Stop.WORKSHOP), T.DAY, 0.34F, 90, Road.MAIN, Rain.AVOID, 0.3F, true, false, false, j(), p("cheerful")),
    EDGE_PATROL("Edge Patrol", s(Stop.OUTSKIRTS, Stop.OUTSKIRTS, Stop.MAIN_ROAD), T.DAY | T.EVENING, 0.44F, 40, Road.ANY, Rain.ANY, 0.3F, false, false, false, j("weaponsmith", "armorer"), p("proud")),
    RIVERSIDE_WALK("Riverside Walk", s(Stop.WATER, Stop.WATER), T.DAY | T.EVENING, 0.36F, 90, Road.ANY, Rain.ANY, 0.3F, false, false, false, j("fisherman"), p()),
    SQUARE_LAP("Lap of the Square", s(Stop.BELL, Stop.MAIN_ROAD, Stop.BELL), T.DAY, 0.40F, 30, Road.MAIN, Rain.ANY, 0.3F, false, false, false, j(), p()),
    NEIGHBOURLY_VISITS("Neighbourly Visits", s(Stop.NEIGHBOR_HOME, Stop.NEIGHBOR_HOME), T.DAY, 0.38F, 100, Road.ANY, Rain.AVOID, 0.3F, false, false, false, j(), p("cheerful")),
    SHORTCUT_TAKER("Shortcut Taker", s(Stop.RANDOM_ROAD, Stop.RANDOM_ROAD), T.DAY, 0.46F, 20, Road.NONE, Rain.ANY, 0.0F, false, true, false, j(), p("grumpy")),
    DAWDLER("Dawdler", s(Stop.RANDOM_ROAD, Stop.RANDOM_ROAD), T.DAY | T.EVENING, 0.28F, 160, Road.ANY, Rain.ANY, 0.2F, true, false, false, j("nitwit"), p("shy")),
    PACER("Pacer", s(Stop.MAIN_ROAD, Stop.MAIN_ROAD, Stop.MAIN_ROAD, Stop.MAIN_ROAD), T.DAY, 0.42F, 20, Road.MAIN, Rain.ANY, 0.0F, false, false, false, j("librarian", "cartographer"), p("grumpy")),
    STARGAZER("Stargazer", s(Stop.OUTSKIRTS), T.EVENING | T.NIGHT, 0.30F, 500, Road.ANY, Rain.AVOID, 0.3F, false, false, true, j("cleric", "librarian"), p("shy")),
    RAIN_WALKER("Rain Walker", s(Stop.RANDOM_ROAD, Stop.RANDOM_ROAD, Stop.RANDOM_ROAD), T.DAY, 0.36F, 60, Road.ANY, Rain.PREFER, 0.1F, false, false, false, j("fisherman"), p("cheerful")),
    RAIN_DODGER("Rain Dodger", s(Stop.HOME, Stop.BELL, Stop.HOME), T.DAY, 0.44F, 40, Road.MAIN, Rain.FLEE, 0.2F, false, false, false, j(), p("grumpy", "proud")),
    BUSYBODY("Busybody", s(Stop.NEIGHBOR_HOME, Stop.BELL, Stop.WORKSHOP), T.DAY, 0.42F, 50, Road.ANY, Rain.ANY, 0.4F, true, true, false, j(), p("chatty")),
    SIDE_STREET_SHUFFLE("Side-Street Shuffle", s(Stop.SIDE_ROAD, Stop.SIDE_ROAD, Stop.SIDE_ROAD), T.DAY, 0.36F, 40, Road.SIDE, Rain.ANY, 0.1F, false, false, false, j(), p("shy")),
    MAIN_ROAD_PARADE("Main Road Parade", s(Stop.MAIN_ROAD, Stop.MAIN_ROAD, Stop.BELL), T.DAY, 0.40F, 40, Road.MAIN, Rain.ANY, 0.4F, false, false, false, j(), p("proud")),
    LOST_AGAIN("Lost Again", s(Stop.WANDER, Stop.WANDER, Stop.WANDER, Stop.WANDER), T.DAY | T.EVENING, 0.38F, 15, Road.ANY, Rain.ANY, 0.0F, true, false, false, j("nitwit"), p()),
    SUPPLY_RUN("Supply Run", s(Stop.FARM, Stop.WORKSHOP, Stop.HOME), T.MORNING | T.MIDDAY, 0.48F, 40, Road.MAIN, Rain.ANY, 0.2F, false, true, false, j("butcher", "leatherworker", "fletcher"), p()),
    WORKSHOP_HOP("Workshop Hop", s(Stop.WORKSHOP, Stop.WORKSHOP, Stop.WORKSHOP), T.DAY, 0.40F, 70, Road.ANY, Rain.ANY, 0.2F, false, true, false, j("librarian", "cartographer", "cleric"), p()),
    BENCH_WARMER("Bench Warmer", s(Stop.RANDOM_ROAD), T.MIDDAY | T.AFTERNOON, 0.32F, 400, Road.ANY, Rain.AVOID, 0.4F, true, false, false, j(), p("grumpy")),
    NIGHT_OWL("Night Owl", s(Stop.BELL, Stop.OUTSKIRTS), T.EVENING | T.NIGHT, 0.36F, 120, Road.MAIN, Rain.ANY, 0.3F, false, false, true, j("cleric"), p("chatty")),
    EARLY_BIRD("Early Bird", s(Stop.BELL, Stop.MAIN_ROAD, Stop.WORK), T.MORNING, 0.44F, 30, Road.MAIN, Rain.ANY, 0.1F, false, false, false, j("farmer", "fisherman"), p("cheerful")),
    LUNCH_BREAK("Lunch Break", s(Stop.BELL, Stop.WORK), T.MIDDAY, 0.40F, 120, Road.ANY, Rain.ANY, 0.5F, false, true, false, j(), p()),
    FLOWER_PICKER("Flower Picker", s(Stop.FLOWERS, Stop.FLOWERS, Stop.FLOWERS), T.DAY, 0.36F, 50, Road.SIDE, Rain.AVOID, 0.2F, false, false, false, j("cleric"), p("cheerful")),
    CROP_COUNTER("Crop Counter", s(Stop.FARM, Stop.FARM, Stop.FARM), T.DAY, 0.38F, 60, Road.ANY, Rain.ANY, 0.0F, false, false, false, j("farmer"), p("grumpy")),
    GOLEM_FAN("Golem Fan", s(Stop.GOLEM), T.DAY, 0.40F, 200, Road.ANY, Rain.ANY, 0.3F, true, false, false, j("nitwit", "none"), p("cheerful")),
    CAT_CHASER("Cat Chaser", s(Stop.CAT, Stop.CAT), T.DAY, 0.44F, 60, Road.NONE, Rain.ANY, 0.1F, true, false, false, j(), p("cheerful", "chatty"));

    /** Places a walk can go. Some need the world (homes, the bell, cats), some only the road map. */
    public enum Stop {
        BELL, HOME, WORK, WORKSHOP, NEIGHBOR_HOME, FARM, WATER, FLOWERS, GOLEM, CAT,
        // decided on the route worker from the road map:
        WANDER, OUTSKIRTS, MAIN_ROAD, SIDE_ROAD, RANDOM_ROAD;

        public boolean onRoads() {
            return ordinal() >= WANDER.ordinal();
        }
    }

    /** Which roads they like: the wide main roads, the narrow side streets, any, or none (cut across). */
    public enum Road { MAIN, SIDE, ANY, NONE }

    /** Rain: don't mind it, don't start in it, only walk in it, or head home the moment it starts. */
    public enum Rain { ANY, AVOID, PREFER, FLEE }

    /** Parts of the day (day time % 24000). */
    public static final class T {
        public static final int MORNING = 1;    //     0 - 3000  (6am - 9am)
        public static final int MIDDAY = 2;     //  3000 - 8000
        public static final int AFTERNOON = 4;  //  8000 - 11000
        public static final int EVENING = 8;    // 11000 - 13000 (sunset)
        public static final int NIGHT = 16;     // 13000 - 14000 (only the stubborn ones, then bed)
        public static final int DAY = MORNING | MIDDAY | AFTERNOON;

        public static int now(long dayTime) {
            long t = Math.floorMod(dayTime, 24000L);
            return t < 3000 ? MORNING : t < 8000 ? MIDDAY : t < 11000 ? AFTERNOON : t < 13000 ? EVENING
                    : t < 14000 ? NIGHT : 0;
        }
    }

    public final String title;
    public final Stop[] stops;
    public final int times;
    /** Walk speed (the brain's speed modifier; vanilla strolls are 0.4 to 0.6). */
    public final float pace;
    /** Ticks they stand around at each stop. */
    public final int linger;
    public final Road road;
    public final Rain rain;
    /** Chance a neighbour comes along. */
    public final float social;
    /** Gets distracted by a nearby player (walks over for a look). */
    public final boolean curious;
    /** Can be taken as a break during working hours. */
    public final boolean breakOk;
    /** Keeps walking even when the village routine wants them elsewhere (evening and night walkers). */
    public final boolean stubborn;
    final Set<String> jobs;
    final Set<String> personalities;

    RouteTag(String title, Stop[] stops, int times, float pace, int linger, Road road, Rain rain, float social,
             boolean curious, boolean breakOk, boolean stubborn, Set<String> jobs, Set<String> personalities) {
        this.title = title;
        this.stops = stops;
        this.times = times;
        this.pace = pace;
        this.linger = linger;
        this.road = road;
        this.rain = rain;
        this.social = social;
        this.curious = curious;
        this.breakOk = breakOk;
        this.stubborn = stubborn;
        this.jobs = jobs;
        this.personalities = personalities;
    }

    /** The id used in dialogue lines (route=evening_stroll). */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean fits(int period, boolean raining) {
        if ((times & period) == 0) {
            return false;
        }
        return switch (rain) {
            case AVOID, FLEE -> !raining;
            case PREFER -> raining;
            default -> true;
        };
    }

    /** How strongly this tag suits a villager with this job and personality (for handing tags out). */
    double affinity(String job, String personality) {
        double w = 1.0D;
        if (jobs.contains(job)) {
            w += 3.0D;
        }
        if (personalities.contains(personality)) {
            w += 2.0D;
        }
        return w;
    }

    /**
     * The three tags a villager walks by, for life: a weighted draw without repeats, seeded by its UUID so it
     * never changes and needs no saving.
     */
    public static RouteTag[] forVillager(java.util.UUID id, String job, String personality) {
        java.util.Random r = new java.util.Random(id.getMostSignificantBits() * 31L ^ id.getLeastSignificantBits() ^ 0x5EEDL);
        RouteTag[] all = values();
        double[] w = new double[all.length];
        for (int i = 0; i < all.length; i++) {
            w[i] = all[i].affinity(job, personality);
        }
        RouteTag[] out = new RouteTag[3];
        for (int k = 0; k < 3; k++) {
            double total = 0;
            for (double x : w) {
                total += x;
            }
            double roll = r.nextDouble() * total;
            int pick = all.length - 1;
            for (int i = 0; i < all.length; i++) {
                roll -= w[i];
                if (roll < 0) {
                    pick = i;
                    break;
                }
            }
            out[k] = all[pick];
            w[pick] = 0;
        }
        return out;
    }

    private static Stop[] s(Stop... stops) {
        return stops;
    }

    private static Set<String> j(String... jobs) {
        return Set.of(jobs);
    }

    private static Set<String> p(String... personalities) {
        return Set.of(personalities);
    }
}
