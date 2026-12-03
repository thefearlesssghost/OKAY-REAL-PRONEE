package com.pronemod.client;

import com.pronemod.BlockCampfire;
import com.pronemod.CommonProxy;
import com.pronemod.EntitySeat;
import com.pronemod.ItemMarshmallow;
import com.pronemod.ProneConfig;
import com.pronemod.ProneMod;
import com.pronemod.TileEntityCampfire;
import com.pronemod.network.MessageHello;
import com.pronemod.network.MessageSyncPose;
import net.minecraft.block.BlockPlanks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;


import java.util.Random;

public class ClientProxy extends CommonProxy {
    @Override
    public void preInit() {
        Item[] items = {ProneMod.burger, ProneMod.baconBurger, ProneMod.kitchenKnife, ProneMod.rawBacon, ProneMod.cookedBacon,
                ProneMod.marshmallow, ProneMod.marshmallowGolden, ProneMod.marshmallowBurnt};
        for (int i = 0; i < items.length; i++) {
            ModelLoader.setCustomModelResourceLocation(items[i], 0,
                    new ModelResourceLocation(ProneMod.MODID + ":" + ProneMod.ITEM_NAMES[i], "inventory"));
        }
        ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(ProneMod.campfire), 0,
                new ModelResourceLocation(ProneMod.MODID + ":campfire", "inventory"));
        Item bench = Item.getItemFromBlock(ProneMod.logSeat);
        for (BlockPlanks.EnumType wood : BlockPlanks.EnumType.values()) {
            ModelLoader.setCustomModelResourceLocation(bench, wood.getMetadata(),
                    new ModelResourceLocation(ProneMod.MODID + ":log_seat_" + wood.getName(), "inventory"));
        }
        RenderingRegistry.registerEntityRenderingHandler(EntitySeat.class, manager -> new RenderSeat(manager));
    }

    @Override
    public void init() {
        ClientEvents.registerKeys();
        MinecraftForge.EVENT_BUS.register(new ClientEvents());
        MinecraftForge.EVENT_BUS.register(new PoseRenderer());
        MinecraftForge.EVENT_BUS.register(this);
        ClientRegistry.bindTileEntitySpecialRenderer(TileEntityCampfire.class, new TileEntityCampfireRenderer());
    }

    /** Saved from the in-game config screen. In singleplayer you're also the server, so seats follow along. */
    @SubscribeEvent
    public void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (ProneMod.MODID.equals(event.modID)) {
            ProneConfig.sync();
            if (Minecraft.getMinecraft().isSingleplayer()) {
                ClientEvents.onHello(MessageHello.fromConfig());
            }
        }
    }

    // Packets arrive on the network thread; hop onto the game thread before touching the world

    @Override
    public void handleSync(final MessageSyncPose message) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            ClientEvents.onSync(message.entityId, message.pose, message.bodyYaw, message.force);
        });
    }

    @Override
    public void handleHello(final MessageHello message) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            ClientEvents.onHello(message);
        });
    }

    /**
     * The roasting meter above the hotbar while you hold a marshmallow over the fire: it fills up as it toasts,
     * the golden part is when to pull it out, and past that it catches fire. A wisp of smoke near the end.
     */
    @Override
    public void roasting(EntityPlayer player, int ticks, boolean awayFromFire) {
        Minecraft mc = Minecraft.getMinecraft();
        if (player != mc.thePlayer) {
            return;
        }
        if (awayFromFire) {
            mc.playerController.onStoppedUsingItem(player);
            return;
        }
        final int bars = 28;
        StringBuilder meter = new StringBuilder();
        for (int i = 0; i < bars; i++) {
            int at = (i * ItemMarshmallow.BURNS_AT) / bars;
            boolean done = at < ticks;
            boolean golden = at >= ItemMarshmallow.GOLDEN_AT;
            EnumChatFormatting color = golden ? (done ? EnumChatFormatting.YELLOW : EnumChatFormatting.GOLD)
                    : (done ? EnumChatFormatting.WHITE : EnumChatFormatting.DARK_GRAY);
            meter.append(color).append('|');
        }
        String key = ticks >= ItemMarshmallow.BURNS_AT ? "item.pronemod.marshmallow.burning"
                : ticks >= ItemMarshmallow.GOLDEN_AT ? "item.pronemod.marshmallow.ready"
                : "item.pronemod.marshmallow.roasting";
        mc.ingameGUI.setRecordPlaying(I18n.format(key) + "  " + meter, false);

        if (ticks > ItemMarshmallow.BURNS_AT - 25 && player.worldObj.rand.nextInt(3) == 0) {
            Vec3 look = player.getLookVec();
            player.worldObj.spawnParticle(EnumParticleTypes.SMOKE_NORMAL,
                    player.posX + look.xCoord * 1.2D, player.posY + player.getEyeHeight() - 0.3D + look.yCoord * 1.2D,
                    player.posZ + look.zCoord * 1.2D, 0.0D, 0.03D, 0.0D);
        }
    }

    /**
     * A lit campfire, every tick: a steady column of smoke (much taller over a hay bale), the odd spark and
     * crackle, and while food is cooking, smoke off the food, spitting fat and a sizzle now and then.
     */
    @Override
    public void campfireTick(TileEntityCampfire campfire) {
        World world = campfire.getWorld();
        if (world == null || !campfire.isLit()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) {
            return;
        }
        BlockPos pos = campfire.getPos();
        Random r = world.rand;
        double x = pos.getX() + 0.5D;
        double y = pos.getY();
        double z = pos.getZ() + 0.5D;
        boolean signal = BlockCampfire.isSignalFire(world, pos);

        // Every loaded campfire ticks, out to your render distance: only the ones near you make anything,
        // except a signal fire's smoke, which is meant to be seen from far off. Respects Particles: Decreased/Minimal.
        double distSq = mc.thePlayer.getDistanceSq(x, y, z);
        int particles = mc.gameSettings.particleSetting;
        boolean near = distSq < 32.0D * 32.0D;
        boolean smokeRange = distSq < (signal ? 160.0D * 160.0D : 64.0D * 64.0D);
        if (ProneConfig.campfireSmoke && smokeRange && particles < 2 && r.nextInt((signal ? 2 : 4) * (particles + 1)) == 0) {
            mc.effectRenderer.addEffect(new CampfireParticles.Smoke(world,
                    x + (r.nextDouble() - 0.5D) * 0.35D, y + 0.5D, z + (r.nextDouble() - 0.5D) * 0.35D, signal));
        }
        if (!near) {
            return;
        }
        if (r.nextInt(12) == 0) {
            world.spawnParticle(EnumParticleTypes.FLAME, x + (r.nextDouble() - 0.5D) * 0.3D, y + 0.35D,
                    z + (r.nextDouble() - 0.5D) * 0.3D, 0.0D, 0.01D, 0.0D);
        }
        if (r.nextInt(40) == 0) {
            world.spawnParticle(EnumParticleTypes.LAVA, x, y + 0.3D, z, 0.0D, 0.0D, 0.0D);
        }
        if (r.nextInt(50) == 0) {
            world.playSound(x, y + 0.5D, z, "fire.fire", 0.4F + r.nextFloat() * 0.4F, 0.6F + r.nextFloat() * 0.6F, false);
        }

        boolean cooking = false;
        for (int i = 0; i < TileEntityCampfire.SLOTS; i++) {
            if (campfire.getFood(i) == null) {
                continue;
            }
            cooking = true;
            float[] p = campfire.slotPos(i);
            double fx = pos.getX() + p[0];
            double fy = y + TileEntityCampfire.GRILL_Y + 0.05D;
            double fz = pos.getZ() + p[1];
            if (r.nextInt(6) == 0) {
                world.spawnParticle(EnumParticleTypes.SMOKE_NORMAL, fx, fy, fz, 0.0D, 0.02D, 0.0D);
            }
            boolean bacon = campfire.getFood(i).getItem() == ProneMod.rawBacon;
            if (particles < 2 && r.nextInt((bacon ? 5 : 14) * (particles + 1)) == 0) {
                mc.effectRenderer.addEffect(new CampfireParticles.Grease(world, fx, fy, fz));
            }
        }
        if (cooking && r.nextInt(35) == 0) {
            world.playSound(x, y + 0.5D, z, ProneMod.MODID + ":campfire.sizzle",
                    0.3F + r.nextFloat() * 0.2F, 0.85F + r.nextFloat() * 0.3F, false);
        }
    }
}
