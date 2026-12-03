package com.pronemod;

import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSetPose;
import com.pronemod.network.MessageSit;
import com.pronemod.network.MessageSyncPose;
import net.minecraft.block.Block;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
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
 * Poses (prone, sit, lie back, wave) picked from a pose wheel, seats on stairs and slabs, stackable burgers,
 * bacon, a kitchen knife and a campfire to cook on.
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
    public static final String VERSION = "1.4.1";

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
    public static Item marshmallow;
    public static Block campfire;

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
    public static final String[] ITEM_NAMES = {"burger", "bacon_burger", "kitchen_knife", "raw_bacon", "cooked_bacon"};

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

        // Roast over a campfire: hold it out, let go when it's golden
        marshmallow = registerItem(new ItemMarshmallow(), "marshmallow", CreativeTabs.tabFood);

        campfire = new BlockCampfire().setUnlocalizedName(MODID + ".campfire").setCreativeTab(CreativeTabs.tabDecorations);
        GameRegistry.registerBlock(campfire, "campfire");
        GameRegistry.registerTileEntity(TileEntityCampfire.class, MODID + ":campfire");

        // The invisible seat you ride while sitting on stairs/slabs (tracked 80 blocks out, never moves)
        EntityRegistry.registerModEntity(EntitySeat.class, "seat", 0, instance, 80, 20, false);

        GameRegistry.addShapelessRecipe(new ItemStack(burger), Items.bread, Items.cooked_beef);
        GameRegistry.addShapelessRecipe(new ItemStack(baconBurger), burger, cookedBacon);
        GameRegistry.addShapelessRecipe(new ItemStack(baconBurger), Items.bread, Items.cooked_beef, cookedBacon);
        // An iron ingot on top of a stick: fits the 2x2 grid in your inventory
        GameRegistry.addRecipe(new ItemStack(kitchenKnife), "I", "S", 'I', Items.iron_ingot, 'S', Items.stick);
        GameRegistry.addShapelessRecipe(new ItemStack(marshmallow), Items.stick, Items.sugar, Items.sugar);
        GameRegistry.addSmelting(rawBacon, new ItemStack(cookedBacon), 0.35F);
        // Sticks over coal (or charcoal) on a row of any logs
        GameRegistry.addRecipe(new ShapedOreRecipe(new ItemStack(campfire), " S ", "SCS", "LLL",
                'S', "stickWood", 'C', new ItemStack(Items.coal, 1, OreDictionary.WILDCARD_VALUE), 'L', "logWood"));

        network = NetworkRegistry.INSTANCE.newSimpleChannel(MODID);
        network.registerMessage(MessageSetPose.Handler.class, MessageSetPose.class, 0, Side.SERVER);
        network.registerMessage(MessageSyncPose.Handler.class, MessageSyncPose.class, 1, Side.CLIENT);
        network.registerMessage(MessageHello.Handler.class, MessageHello.class, 2, Side.CLIENT);
        network.registerMessage(MessageSit.Handler.class, MessageSit.class, 3, Side.SERVER);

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
