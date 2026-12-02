package com.pronemod;

import com.google.common.collect.Multimap;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * A kitchen knife: a light weapon (2 hearts a hit) that lasts about as long as iron tools.
 * Pigs killed with it can drop raw bacon (see CommonEvents). Repair it with an iron ingot on an anvil.
 */
public class ItemKitchenKnife extends Item {
    private static final double ATTACK_BONUS = 3.0D;

    public ItemKitchenKnife() {
        setMaxStackSize(1);
        setMaxDamage(250);
        setCreativeTab(CreativeTabs.tabTools);
    }

    @Override
    public boolean hitEntity(ItemStack stack, EntityLivingBase target, EntityLivingBase attacker) {
        stack.damageItem(1, attacker);
        return true;
    }

    /** Held like a tool, not like a flat item. */
    @Override
    public boolean isFull3D() {
        return true;
    }

    @Override
    public boolean getIsRepairable(ItemStack toRepair, ItemStack repair) {
        return repair.getItem() == Items.iron_ingot;
    }

    @Override
    public Multimap<String, AttributeModifier> getItemAttributeModifiers() {
        Multimap<String, AttributeModifier> modifiers = super.getItemAttributeModifiers();
        modifiers.put(SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName(),
                new AttributeModifier(itemModifierUUID, "Weapon modifier", ATTACK_BONUS, 0));
        return modifiers;
    }
}
