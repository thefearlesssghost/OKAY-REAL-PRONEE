package com.pronemod;

import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSetPose;
import com.pronemod.network.MessageSit;
import com.pronemod.network.MessageSyncPose;
import com.pronemod.network.MessageTalk;
import net.minecraft.block.Block;
import net.minecraft.block.BlockPlanks;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import net.minecraftforge.fml.common.registry.GameRegistry;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapedOreRecipe;

/**
 * Poses (prone, sit, lie back, wave) picked from a pose wheel, seats on stairs, slabs and log benches, stackable
 * burgers, bacon, a kitchen knife, and a campfire to cook on, roast marshmallows over and sit around.
 *
 * Install on the client, and on the server too for multiplayer (singleplayer just needs the client).
 */
@Mod(
        modid = ProneMod.MODID,
        name = ProneMod.NAME,
        version = ProneMod.VERSION,
        acceptedMinecraftVersions = "[1.8.9]",
        acceptableRemoteVersions = "*",
        guiFactory = "com.pronemod.client.ConfigGuiFactory"
)
public class ProneMod {
    public static final String MODID = "pronemod";
    public static final String NAME = "Prone";
    public static final String VERSION = "1.6.0";

    @Mod.Instance(MODID)
    public static ProneMod instance;

    @SidedProxy(clientSide = "com.pronemod.client.ClientProxy", serverSide = "com.pronemod.CommonProxy")
    public static CommonProxy proxy;

    public static SimpleNetworkWrapper network;

    public static Item burger;
    public static Item baconBurger;
    public static Item kitchenKnife;
    public static Item rawBacon;
    public static Item cookedBacon;
    public static Block campfire;
    public static Block logSeat;
    public static Item marshmallow;
    public static Item marshmallowGolden;
    public static Item marshmallowBurnt;

    /**
     * Every burger stack you can build: patties, rashers of bacon, block name. Each is its own block (see
     * BlockBurger). Keep in sync with STACKS in tools/burgermodel.py, which makes their models.
     */
    private static final Object[][] STACKS = {
            {1, 0, "burger_placed"},
            {1, 1, "bacon_burger_placed"},
            {2, 0, "double_burger_placed"},
            {2, 1, "double_bacon_burger_placed"},
            {2, 2, "double_bacon_burger_extra_placed"},
            {3, 0, "triple_burger_placed"},
            {3, 1, "triple_bacon_burger_placed"},
            {3, 2, "triple_bacon_burger_extra_placed"},
            {3, 3, "triple_bacon_burger_max_placed"},
    };

    /** The names below are also the model/texture names under assets/pronemod. */
    public static final String[] ITEM_NAMES = {"burger", "bacon_burger", "kitchen_knife", "raw_bacon", "cooked_bacon",
            "marshmallow", "marshmallow_golden", "marshmallow_burnt"};

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        ProneConfig.load(event.getSuggestedConfigurationFile());

        // Burgers: an item you can eat, which turns into a block when you set it down. Right-clicking a placed
        // burger with another (or with cooked bacon) swaps it for the next bigger stack.
        for (Object[] stack : STACKS) {
            String name = (String) stack[2];
            BlockBurger block = new BlockBurger((Integer) stack[0], (Integer) stack[1]);
            block.setUnlocalizedName(MODID + "." + name.substring(0, name.length() - "_placed".length()));
            GameRegistry.registerBlock(block, (Class<? extends ItemBlock>) null, name);
        }
        int bun = ProneConfig.burgerHunger;
        int rasher = ProneConfig.baconHunger;
        burger = registerItem(new ItemBurger(BlockBurger.get(1, 0), bun, 0.9F, false), "burger", CreativeTabs.tabFood);
        baconBurger = registerItem(new ItemBurger(BlockBurger.get(1, 1), bun + rasher, 0.9F, true), "bacon_burger",
                CreativeTabs.tabFood);

        // Bacon: dropped by pigs killed with the kitchen knife, cooked in a furnace or on a campfire
        kitchenKnife = registerItem(new ItemKitchenKnife(), "kitchen_knife", CreativeTabs.tabTools);
        rawBacon = registerItem(new ItemBacon(1, 0.3F, false), "raw_bacon", CreativeTabs.tabFood);
        cookedBacon = registerItem(new ItemBacon(rasher, 0.6F, true), "cooked_bacon", CreativeTabs.tabFood);

        campfire = new BlockCampfire().setUnlocalizedName(MODID + ".campfire").setCreativeTab(CreativeTabs.tabDecorations);
        GameRegistry.registerBlock(campfire, "campfire");
        GameRegistry.registerTileEntity(TileEntityCampfire.class, MODID + ":campfire");

        // Log benches to sit around the fire on, one for each kind of wood
        logSeat = new BlockLogSeat().setUnlocalizedName(MODID + ".log_seat");
        GameRegistry.registerBlock(logSeat, ItemLogSeat.class, "log_seat");
        Blocks.fire.setFireInfo(logSeat, 5, 5);

        // Marshmallows on sticks: roast them over a campfire (see ItemMarshmallow)
        marshmallow = registerItem(new ItemMarshmallow(), "marshmallow", CreativeTabs.tabFood);
        marshmallowGolden = registerItem(new ItemRoastedMarshmallow(4, 0.8F, true), "marshmallow_golden",
                CreativeTabs.tabFood);
        marshmallowBurnt = registerItem(new ItemRoastedMarshmallow(1, 0.1F, false), "marshmallow_burnt",
                CreativeTabs.tabFood);

        // The invisible seat you ride while sitting on stairs/slabs (tracked 80 blocks out, never moves)
        EntityRegistry.registerModEntity(EntitySeat.class, "seat", 0, instance, 80, 20, false);

        GameRegistry.addShapelessRecipe(new ItemStack(burger), Items.bread, Items.cooked_beef);
        GameRegistry.addShapelessRecipe(new ItemStack(baconBurger), burger, cookedBacon);
        GameRegistry.addShapelessRecipe(new ItemStack(baconBurger), Items.bread, Items.cooked_beef, cookedBacon);
        // An iron ingot on top of a stick: fits the 2x2 grid in your inventory
        GameRegistry.addRecipe(new ItemStack(kitchenKnife), "I", "S", 'I', Items.iron_ingot, 'S', Items.stick);
        GameRegistry.addSmelting(rawBacon, new ItemStack(cookedBacon), 0.35F);
        // Sticks over coal (or charcoal) on a row of any logs
        GameRegistry.addRecipe(new ShapedOreRecipe(new ItemStack(campfire), " S ", "SCS", "LLL",
                'S', "stickWood", 'C', new ItemStack(Items.coal, 1, OreDictionary.WILDCARD_VALUE), 'L', "logWood"));
        // Two logs side by side make two benches of the same wood
        for (BlockPlanks.EnumType wood : BlockPlanks.EnumType.values()) {
            int meta = wood.getMetadata();
            ItemStack log = meta < 4 ? new ItemStack(Blocks.log, 1, meta) : new ItemStack(Blocks.log2, 1, meta - 4);
            GameRegistry.addRecipe(new ItemStack(logSeat, 2, meta), "LL", 'L', log);
        }
        // Sugar and an egg, whipped up and pushed onto a stick
        GameRegistry.addShapelessRecipe(new ItemStack(marshmallow, 2), Items.sugar, Items.sugar, Items.egg,
                Items.stick, Items.stick);

        network = NetworkRegistry.INSTANCE.newSimpleChannel(MODID);
        network.registerMessage(MessageSetPose.Handler.class, MessageSetPose.class, 0, Side.SERVER);
        network.registerMessage(MessageSyncPose.Handler.class, MessageSyncPose.class, 1, Side.CLIENT);
        network.registerMessage(MessageHello.Handler.class, MessageHello.class, 2, Side.CLIENT);
        network.registerMessage(MessageSit.Handler.class, MessageSit.class, 3, Side.SERVER);
        network.registerMessage(MessageTalk.Handler.class, MessageTalk.class, 4, Side.SERVER);

        VillagerChat.load(event.getModLog());

        proxy.preInit();
    }

    private static Item registerItem(Item item, String name, CreativeTabs tab) {
        item.setUnlocalizedName(MODID + "." + name).setCreativeTab(tab);
        GameRegistry.registerItem(item, name);
        return item;
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        ProneAchievements.init();
        MinecraftForge.EVENT_BUS.register(new CommonEvents());
        MinecraftForge.EVENT_BUS.register(new VillagerChat()); // (in 1.8.9 this is also FML's bus, for ticks)
        proxy.init();
    }

    /** Server: a short message above the player's hotbar (translated on their side). */
    public static void status(EntityPlayer player, String key) {
        if (player instanceof EntityPlayerMP) {
            ((EntityPlayerMP) player).playerNetServerHandler.sendPacket(
                    new S02PacketChat(new ChatComponentTranslation(key), (byte) 2));
        }
    }
}
