package com.pronemod.client;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.world.World;

/** The campfire's own particles: a tall, slow column of smoke, and spitting fat from food on the fire. */
public final class CampfireParticles {
    private CampfireParticles() {
    }

    /**
     * Big soft puffs that drift up slowly, swelling as they rise and fading out near the top. Over a hay bale
     * they rise faster and last much longer, making a signal column you can see from far away.
     */
    public static class Smoke extends EntityFX {
        private final float startAlpha;
        private final float fullScale;

        public Smoke(World world, double x, double y, double z, boolean signal) {
            super(world, x, y, z, 0.0D, 0.0D, 0.0D);
            motionX = (rand.nextDouble() - 0.5D) * 0.006D;
            motionZ = (rand.nextDouble() - 0.5D) * 0.006D;
            motionY = signal ? 0.09D + rand.nextDouble() * 0.02D : 0.045D + rand.nextDouble() * 0.015D;
            particleMaxAge = signal ? 240 + rand.nextInt(80) : 80 + rand.nextInt(40);
            fullScale = 3.5F + rand.nextFloat() * 2.0F;
            particleScale = fullScale * 0.5F;
            float grey = 0.62F + rand.nextFloat() * 0.18F;
            setRBGColorF(grey, grey, grey);
            startAlpha = 0.7F + rand.nextFloat() * 0.15F;
            setAlphaF(startAlpha);
            setParticleTextureIndex(3);
            noClip = false;
        }

        @Override
        public void onUpdate() {
            prevPosX = posX;
            prevPosY = posY;
            prevPosZ = posZ;
            if (particleAge++ >= particleMaxAge) {
                setDead();
                return;
            }
            float life = (float) particleAge / (float) particleMaxAge;
            // swell to full size over the first half of its life
            particleScale = fullScale * (0.5F + 0.5F * Math.min(1.0F, life * 2.0F));
            setAlphaF(life < 0.6F ? startAlpha : startAlpha * (1.0F - (life - 0.6F) / 0.4F));
            // a lazy sideways wander, as if there were a light breeze
            motionX += (rand.nextDouble() - 0.5D) * 0.0012D;
            motionZ += (rand.nextDouble() - 0.5D) * 0.0012D;
            moveEntity(motionX, motionY, motionZ);
            if (isCollidedVertically && motionY > 0.0D) {
                // hit a ceiling: spread out under it instead
                motionX *= 1.6D;
                motionZ *= 1.6D;
            }
        }
    }

    /** A drop of hot fat spitting up off cooking food. */
    public static class Grease extends EntityFX {
        public Grease(World world, double x, double y, double z) {
            super(world, x, y, z, 0.0D, 0.0D, 0.0D);
            motionX = (rand.nextDouble() - 0.5D) * 0.05D;
            motionZ = (rand.nextDouble() - 0.5D) * 0.05D;
            motionY = 0.1D + rand.nextDouble() * 0.06D;
            particleGravity = 0.9F;
            particleMaxAge = 8 + rand.nextInt(6);
            particleScale = 0.3F + rand.nextFloat() * 0.25F;
            setRBGColorF(1.0F, 0.93F, 0.62F);
            setParticleTextureIndex(4);
        }
    }
}
