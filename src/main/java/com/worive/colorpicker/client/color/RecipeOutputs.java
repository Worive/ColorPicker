package com.worive.colorpicker.client.color;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.SetMultimap;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.FuelRecipeHandler;
import codechicken.nei.recipe.GuiCraftingRecipe;
import codechicken.nei.recipe.ICraftingHandler;
import codechicken.nei.recipe.InformationHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;

final class RecipeOutputs {

    private static final Logger LOG = LogManager.getLogger("ColorPicker");
    private final Map<Item, SetMultimap<Integer, NBTTagCompound>> outputs = new IdentityHashMap<>();

    RecipeOutputs() {
        for (IRecipe recipe : CraftingManager.getInstance()
            .getRecipeList()) {
            try {
                add(recipe.getRecipeOutput());
            } catch (RuntimeException failure) {
                LOG.warn(
                    "Could not read recipe output from {}",
                    recipe.getClass()
                        .getName(),
                    failure);
            }
        }
        for (ItemStack result : FurnaceRecipes.smelting()
            .getSmeltingList()
            .values()) {
            add(result);
        }
        if (Loader.isModLoaded("NotEnoughItems")) {
            try {
                addNeiOutputs();
            } catch (LinkageError incompatibleNei) {
                LOG.debug("NEI recipe catalogue is unavailable in this version", incompatibleNei);
            } catch (RuntimeException failure) {
                LOG.warn("Could not read the NEI recipe catalogue", failure);
            }
        }
    }

    boolean contains(ItemStack stack) {
        SetMultimap<Integer, NBTTagCompound> variants = outputs.get(stack.getItem());
        if (variants == null) {
            return false;
        }
        NBTTagCompound tag = stack.getTagCompound();
        return variants.containsEntry(stack.getItemDamage(), tag)
            || variants.containsEntry(OreDictionary.WILDCARD_VALUE, tag);
    }

    private void add(ItemStack stack) {
        if (stack != null && stack.getItem() != null) {
            NBTTagCompound tag = stack.getTagCompound();
            outputs.computeIfAbsent(stack.getItem(), item -> HashMultimap.create())
                .put(stack.getItemDamage(), tag == null ? null : (NBTTagCompound) tag.copy());
        }
    }

    @Optional.Method(modid = "NotEnoughItems")
    private void addNeiOutputs() {
        for (ICraftingHandler handler : GuiCraftingRecipe.getCraftingHandlers("all")) {
            if (handler instanceof FuelRecipeHandler || handler instanceof InformationHandler) {
                continue;
            }
            try {
                for (int i = 0; i < handler.numRecipes(); i++) {
                    PositionedStack primary = handler.getResultStack(i);
                    // This NEI API uses the other stacks for multiple outputs when there is no primary result.
                    List<PositionedStack> results = primary == null ? handler.getOtherStacks(i)
                        : Collections.singletonList(primary);
                    for (PositionedStack result : results) {
                        for (ItemStack variant : result.items) {
                            add(variant);
                        }
                    }
                }
            } catch (RuntimeException failure) {
                LOG.warn("Could not read recipe outputs from {}", handler.getHandlerId(), failure);
            }
        }
    }
}
