package com.survivaltweaks.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import com.survivaltweaks.KeepInventory;
import com.survivaltweaks.WorldState;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.item.v1.EnchantingContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * In-game tests for Survival Tweaks (Fabric GameTest API). NOT part of the released
 * mod: this is a separate test mod in src/gametest. `./gradlew runGameTest` (also
 * run by every `./gradlew build`) starts a real server, runs every test and fails
 * if one fails.
 *
 * Tests use a real survival ServerPlayer with a fake network connection, so totem,
 * keep-inventory, anvil, hunger and bed code run exactly as for a real player.
 */
public class SurvivalTweaksGameTests {
    // ------------------------------------------------------------------ helpers

    /** A real survival ServerPlayer with a fake connection, placed in the test area. */
    private static ServerPlayer player(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                new GameProfile(UUID.randomUUID(), "st-test-" + UUID.randomUUID().toString().substring(0, 4)), false);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        markClientLoaded(player);
        var pos = helper.absoluteVec(new net.minecraft.world.phys.Vec3(0.5, 1, 0.5));
        player.snapTo(pos.x, pos.y, pos.z, 0, 0);
        return player;
    }

    /** Players can't be hurt until their client reports "loaded"; the fake client never does. */
    private static void markClientLoaded(ServerPlayer player) {
        try {
            var method = player.connection.getClass().getDeclaredMethod("markClientLoaded");
            method.setAccessible(true);
            method.invoke(player.connection);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void remove(ServerPlayer player) {
        player.level().getServer().getPlayerList().remove(player);
    }

    private static void sleepInBed(GameTestHelper helper, ServerPlayer player) {
        BlockPos pos = player.blockPosition();
        var bed = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("red_bed")).defaultBlockState();
        helper.getLevel().setBlock(pos, bed, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        check(helper, player.startSleeping(pos), "could not lie down in the bed");
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw helper.assertionException(message);
        }
    }

    private static Holder<Enchantment> enchantment(GameTestHelper helper, ResourceKey<Enchantment> key) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private static int levelOf(ItemStack stack, Holder<Enchantment> enchantment) {
        return EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack);
    }

    // ------------------------------------------------------------------ totem

    @GameTest(maxTicks = 200)
    public void totemFromInventory(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.getInventory().setItem(20, new ItemStack(Items.TOTEM_OF_UNDYING));
        p.hurtServer(helper.getLevel(), p.damageSources().generic(), 1000f);
        check(helper, p.isAlive() && !p.isDeadOrDying(), "player died although a totem was in the inventory");
        check(helper, p.getInventory().getItem(20).isEmpty(), "totem was not used up");
        check(helper, p.hasEffect(MobEffects.REGENERATION) && p.hasEffect(MobEffects.ABSORPTION)
                && p.hasEffect(MobEffects.FIRE_RESISTANCE), "totem effects missing");
        remove(p);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void totemSavesFromVoid(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        p.hurtServer(helper.getLevel(), p.damageSources().fellOutOfWorld(), 1000f);
        check(helper, p.isAlive() && !p.isDeadOrDying(), "void killed the player despite a totem");
        check(helper, p.getOffhandItem().isEmpty(), "totem was not used up");
        check(helper, p.hasEffect(MobEffects.SLOW_FALLING), "no slow falling after void rescue");
        remove(p);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void killStillKills(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.getInventory().setItem(20, new ItemStack(Items.TOTEM_OF_UNDYING));
        p.hurtServer(helper.getLevel(), p.damageSources().genericKill(), Float.MAX_VALUE);
        check(helper, p.isDeadOrDying(), "/kill damage did not kill (totem must not save from it)");
        remove(p);
        helper.succeed();
    }

    // ------------------------------------------------------------------ keep inventory

    @GameTest(maxTicks = 200)
    public void keepInventory(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = player(helper);
        p.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));          // tool -> kept
        p.getInventory().setItem(1, new ItemStack(Items.DIRT, 32));                 // material -> drops
        p.getInventory().setItem(2, new ItemStack(Items.NETHERITE_SWORD));          // unbreakable -> kept, no wear
        p.getInventory().setItem(20, new ItemStack(Items.IRON_PICKAXE));            // main inventory -> drops
        p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));    // armor -> kept
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));      // no durability -> drops
        p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));           // tool -> kept
        ItemStack worn = new ItemStack(Items.IRON_SWORD);
        worn.setDamageValue(worn.getMaxDamage() - 2);                                // nearly broken -> stops at 1 left
        p.getInventory().setItem(3, worn);

        p.hurtServer(level, p.damageSources().genericKill(), Float.MAX_VALUE);
        check(helper, p.isDeadOrDying(), "player did not die");
        check(helper, p.hasAttached(KeepInventory.KEPT_ITEMS),
                "kept items were not stored on the dead player");

        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(p.blockPosition()).inflate(8));
        List<String> dropped = new ArrayList<>();
        for (ItemEntity e : drops) {
            dropped.add(e.getItem().getItem().toString());
        }
        check(helper, drops.stream().anyMatch(e -> e.getItem().is(Items.DIRT)), "dirt did not drop: " + dropped);
        check(helper, drops.stream().anyMatch(e -> e.getItem().is(Items.IRON_PICKAXE)), "main inventory did not drop: " + dropped);
        check(helper, drops.stream().anyMatch(e -> e.getItem().is(Items.CARVED_PUMPKIN)), "pumpkin did not drop: " + dropped);
        for (var kept : List.of(Items.DIAMOND_PICKAXE, Items.NETHERITE_SWORD, Items.IRON_CHESTPLATE, Items.SHIELD, Items.IRON_SWORD)) {
            check(helper, drops.stream().noneMatch(e -> e.getItem().is(kept)), kept + " was dropped (duplication risk)");
        }

        ServerPlayer respawned = level.getServer().getPlayerList().respawn(p, false, Entity.RemovalReason.KILLED);
        markClientLoaded(respawned);
        ItemStack pick = respawned.getInventory().getItem(0);
        check(helper, pick.is(Items.DIAMOND_PICKAXE), "pickaxe not back in hotbar slot 0: " + pick);
        int expected = (int) Math.ceil(pick.getMaxDamage() * 0.20);
        check(helper, pick.getDamageValue() == expected, "pickaxe wear " + pick.getDamageValue() + " != " + expected);
        ItemStack sword = respawned.getInventory().getItem(2);
        check(helper, sword.is(Items.NETHERITE_SWORD) && sword.getDamageValue() == 0, "netherite sword lost/worn: " + sword);
        ItemStack ironSword = respawned.getInventory().getItem(3);
        check(helper, ironSword.is(Items.IRON_SWORD) && ironSword.getDamageValue() == ironSword.getMaxDamage() - 1,
                "nearly broken sword should stop at 1 durability: " + ironSword);
        check(helper, respawned.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "chestplate not back");
        check(helper, respawned.getItemBySlot(EquipmentSlot.OFFHAND).is(Items.SHIELD), "shield not back");
        check(helper, respawned.getInventory().getItem(1).isEmpty(), "dirt came back (should have dropped)");
        check(helper, !respawned.hasAttached(KeepInventory.KEPT_ITEMS),
                "stored copy not cleared after restoring");
        remove(respawned);
        drops.forEach(Entity::discard);
        helper.succeed();
    }

    // ------------------------------------------------------------------ beds / hunger

    @GameTest(maxTicks = 200)
    public void bedsNeverSkip(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        sleepInBed(helper, p);
        try {
            Field counter = Player.class.getDeclaredField("sleepCounter");
            counter.setAccessible(true);
            counter.setInt(p, 500);
        } catch (ReflectiveOperationException e) {
            throw helper.assertionException("cannot set sleepCounter: " + e);
        }
        check(helper, p.isSleeping(), "player is not sleeping");
        check(helper, !p.isSleepingLongEnough(), "isSleepingLongEnough() is true - the night would be skipped");
        p.stopSleeping();
        remove(p);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void sleepingHeals(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.setHealth(10f);
        sleepInBed(helper, p);
        // BedRework heals every TICKS_PER_HEAL ticks of the player's own tickCount;
        // the mock player doesn't tick on its own, so step its counter to a heal tick.
        p.tickCount = 0;
        helper.runAfterDelay(3, () -> {
            check(helper, p.getHealth() > 10f, "no healing while sleeping (health " + p.getHealth() + ")");
            p.stopSleeping();
            remove(p);
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void betaHunger(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.setHealth(4f);
        // A brand-new player starts with 5 saturation (vanilla) - let the mod use that
        // up first, then "eat bread": 5 food, 6.0 saturation -> 6 HP of Regeneration II.
        helper.runAfterDelay(2, () -> {
            p.removeEffect(MobEffects.REGENERATION);
            p.getFoodData().eat(5, 0.6f);
        });
        helper.runAfterDelay(5, () -> {
            check(helper, p.getFoodData().getFoodLevel() == 17, "food level not pinned at 17: " + p.getFoodData().getFoodLevel());
            check(helper, p.getFoodData().getSaturationLevel() == 0f, "saturation not reset");
            MobEffectInstance regen = p.getEffect(MobEffects.REGENERATION);
            check(helper, regen != null && regen.getAmplifier() == 1, "no Regeneration II after eating");
            check(helper, regen.getDuration() >= 6 * 25 - 5 && regen.getDuration() <= 6 * 25,
                    "regen duration " + regen.getDuration() + " not ~150 ticks (6 HP)");
            remove(p);
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ anvil

    private static AnvilMenu anvil(GameTestHelper helper, ServerPlayer p) {
        return new AnvilMenu(1, p.getInventory(), ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(BlockPos.ZERO)));
    }

    @GameTest(maxTicks = 200)
    public void anvilRepairFree(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.experienceLevel = 0;
        AnvilMenu menu = anvil(helper, p);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(1000);
        sword.set(DataComponents.REPAIR_COST, 7);
        menu.getSlot(0).set(sword);
        menu.getSlot(1).set(new ItemStack(Items.DIAMOND, 2));
        ItemStack result = menu.getSlot(2).getItem();
        check(helper, !result.isEmpty() && result.getDamageValue() < 1000, "no repaired result");
        check(helper, menu.getCost() == 0, "repair costs " + menu.getCost() + " levels");
        check(helper, result.getOrDefault(DataComponents.REPAIR_COST, 0) == 7, "repair raised the prior-work penalty");
        check(helper, menu.getSlot(2).mayPickup(p), "a 0-level player can't take the free repair");
        remove(p);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void anvilRenameFree(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.experienceLevel = 0;
        AnvilMenu menu = anvil(helper, p);
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.REPAIR_COST, 3);
        menu.getSlot(0).set(sword);
        menu.setItemName("Sting");
        ItemStack result = menu.getSlot(2).getItem();
        check(helper, !result.isEmpty(), "no renamed result");
        check(helper, menu.getCost() == 0, "rename costs " + menu.getCost() + " levels");
        check(helper, result.getOrDefault(DataComponents.REPAIR_COST, 0) == 3, "rename raised the prior-work penalty");
        check(helper, menu.getSlot(2).mayPickup(p), "a 0-level player can't take the free rename");
        remove(p);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void anvilEnchantCosts(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        AnvilMenu menu = anvil(helper, p);
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        EnchantmentHelper.updateEnchantments(book, e -> e.set(enchantment(helper, Enchantments.SHARPNESS), 3));
        menu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));
        menu.getSlot(1).set(book);
        check(helper, !menu.getSlot(2).getItem().isEmpty(), "no result for sword + sharpness book");
        check(helper, menu.getCost() > 0, "applying an enchanted book was free (should cost levels)");
        remove(p);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void anvilNoUnbreakingCreative(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        p.setGameMode(GameType.CREATIVE);
        AnvilMenu menu = anvil(helper, p);
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantmentHelper.updateEnchantments(book, e -> e.set(enchantment(helper, Enchantments.UNBREAKING), 3));
        menu.getSlot(0).set(new ItemStack(Items.NETHERITE_SWORD));
        menu.getSlot(1).set(book);
        ItemStack result = menu.getSlot(2).getItem();
        check(helper, result.isEmpty() || levelOf(result, enchantment(helper, Enchantments.UNBREAKING)) == 0,
                "creative anvil put Unbreaking on a netherite sword");
        remove(p);
        helper.succeed();
    }

    // ------------------------------------------------------------------ unbreaking

    @GameTest(maxTicks = 200)
    public void noUnbreakingSupport(GameTestHelper helper) {
        Holder<Enchantment> unbreaking = enchantment(helper, Enchantments.UNBREAKING);
        check(helper, !new ItemStack(Items.NETHERITE_SWORD).canBeEnchantedWith(unbreaking, EnchantingContext.ACCEPTABLE), "netherite sword accepts Unbreaking");
        check(helper, !new ItemStack(Items.ELYTRA).canBeEnchantedWith(unbreaking, EnchantingContext.ACCEPTABLE), "elytra accepts Unbreaking");
        check(helper, new ItemStack(Items.DIAMOND_SWORD).canBeEnchantedWith(unbreaking, EnchantingContext.ACCEPTABLE), "diamond sword no longer accepts Unbreaking");
        check(helper, new ItemStack(Items.NETHERITE_SWORD).canBeEnchantedWith(enchantment(helper, Enchantments.SHARPNESS), EnchantingContext.ACCEPTABLE),
                "netherite sword no longer accepts Sharpness");
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void unbreakingStripped(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        Holder<Enchantment> unbreaking = enchantment(helper, Enchantments.UNBREAKING);
        Holder<Enchantment> sharpness = enchantment(helper, Enchantments.SHARPNESS);
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        EnchantmentHelper.updateEnchantments(sword, e -> {
            e.set(unbreaking, 3);
            e.set(sharpness, 2);
        });
        p.getInventory().setItem(5, sword);
        helper.runAfterDelay(25, () -> {
            ItemStack after = p.getInventory().getItem(5);
            check(helper, levelOf(after, unbreaking) == 0, "Unbreaking not stripped from netherite sword");
            check(helper, levelOf(after, sharpness) == 2, "other enchantments were touched");
            remove(p);
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ items / data

    @GameTest(maxTicks = 200)
    public void rottenFlesh(GameTestHelper helper) {
        Consumable consumable = Items.ROTTEN_FLESH.components().get(DataComponents.CONSUMABLE);
        check(helper, consumable != null, "rotten flesh is not edible");
        boolean slowness = false, nausea = false, hunger = false;
        for (ConsumeEffect effect : consumable.onConsumeEffects()) {
            if (effect instanceof ApplyStatusEffectsConsumeEffect apply) {
                for (MobEffectInstance i : apply.effects()) {
                    slowness |= i.is(MobEffects.SLOWNESS);
                    nausea |= i.is(MobEffects.NAUSEA);
                    hunger |= i.is(MobEffects.HUNGER);
                }
            }
        }
        check(helper, slowness && nausea && !hunger, "rotten flesh effects wrong (slowness=" + slowness
                + ", nausea=" + nausea + ", hunger=" + hunger + ")");
        check(helper, Items.ROTTEN_FLESH.components().has(DataComponents.COMPOSTABLE), "rotten flesh not compostable");
        helper.succeed();
    }

    private static Recipe<?> recipe(GameTestHelper helper, String id) {
        return helper.getLevel().getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, Identifier.parse(id)))
                .map(RecipeHolder::value)
                .orElse(null);
    }

    @GameTest(maxTicks = 200)
    public void recipes(GameTestHelper helper) {
        check(helper, recipe(helper, "survivaltweaks:totem_of_undying") != null, "totem recipe missing");
        check(helper, recipe(helper, "survivaltweaks:leather_from_smoking") != null, "leather smoking recipe missing");
        for (String id : List.of("minecraft:enchanting_table", "minecraft:fletching_table")) {
            Recipe<?> r = recipe(helper, id);
            check(helper, r instanceof ShapelessRecipe, id + " recipe not replaced: " + (r == null ? "missing" : r.getClass().getName()));
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void advancements(GameTestHelper helper) {
        var adv = helper.getLevel().getServer().getAdvancements();
        for (String removed : List.of("adventure/trade", "adventure/hero_of_the_village", "adventure/voluntary_exile",
                "story/cure_zombie_villager", "story/enchant_item", "husbandry/allay_deliver_item_to_player")) {
            check(helper, adv.get(Identifier.withDefaultNamespace(removed)) == null, removed + " still exists");
        }
        var hiredHelp = adv.get(Identifier.withDefaultNamespace("adventure/summon_iron_golem"));
        check(helper, hiredHelp != null && hiredHelp.value().parent()
                .map(id -> id.equals(Identifier.withDefaultNamespace("adventure/root"))).orElse(false),
                "Hired Help missing or not under the Adventure root");
        var hunted = adv.get(Identifier.withDefaultNamespace("adventure/kill_all_mobs"));
        check(helper, hunted != null && !hunted.value().criteria().containsKey("minecraft:witch")
                && !hunted.value().criteria().containsKey("minecraft:pillager")
                && hunted.value().criteria().containsKey("minecraft:frostbite")
                && hunted.value().criteria().containsKey("minecraft:zombie"), "Monsters Hunted not adjusted");
        helper.succeed();
    }

    private static boolean catsSpawnIn(GameTestHelper helper, ResourceKey<Biome> biome) {
        var access = helper.getLevel().registryAccess();
        // Look at the biome the way it would be written to a file, after all mods changed it.
        return Biome.DIRECT_CODEC.encodeStart(access.createSerializationContext(JsonOps.INSTANCE),
                access.lookupOrThrow(Registries.BIOME).getOrThrow(biome).value())
                .getOrThrow().toString().contains("\"minecraft:cat\"");
    }

    @GameTest(maxTicks = 200)
    public void wildCats(GameTestHelper helper) {
        for (var biome : List.of(Biomes.PLAINS, Biomes.FOREST, Biomes.SAVANNA, Biomes.TAIGA, Biomes.SWAMP, Biomes.CHERRY_GROVE)) {
            check(helper, catsSpawnIn(helper, biome), "cats don't spawn in " + biome.identifier());
        }
        for (var biome : List.of(Biomes.DESERT, Biomes.JUNGLE, Biomes.SNOWY_PLAINS, Biomes.OCEAN, Biomes.ICE_CAVES)) {
            check(helper, !catsSpawnIn(helper, biome), "cats spawn in " + biome.identifier());
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ mobs

    @GameTest(maxTicks = 200)
    public void drownedTrident(GameTestHelper helper) {
        Drowned drowned = EntityTypes.DROWNED.create(helper.getLevel(), EntitySpawnReason.TRIGGERED);
        check(helper, drowned != null, "could not create drowned");
        drowned.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.TRIDENT));
        var pos = helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 1, 1.5));
        drowned.snapTo(pos.x, pos.y, pos.z, 0, 0);
        helper.getLevel().addFreshEntity(drowned);
        float chance = drowned.getDropChances().byEquipment(EquipmentSlot.MAINHAND);
        check(helper, chance >= 0.70f - 1e-4f, "trident drop chance " + chance);
        drowned.discard();
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void effectsOnMobs(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityTypes.ZOMBIE, 1, 1, 1);
        check(helper, zombie.addEffect(new MobEffectInstance(MobEffects.POISON, 200)), "zombie refused poison");
        check(helper, zombie.hasEffect(MobEffects.POISON), "zombie has no poison");
        check(helper, zombie.canBeAffected(new MobEffectInstance(MobEffects.REGENERATION, 200)), "zombie immune to regeneration");
        Spider spider = helper.spawnWithNoFreeWill(EntityTypes.SPIDER, 1, 1, 1);
        check(helper, spider.addEffect(new MobEffectInstance(MobEffects.POISON, 200)) && spider.hasEffect(MobEffects.POISON),
                "spider refused poison");
        WitherBoss wither = helper.spawnWithNoFreeWill(EntityTypes.WITHER, 1, 1, 1);
        wither.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200));
        check(helper, wither.hasEffect(MobEffects.SLOWNESS), "wither refused slowness");
        EnderDragon dragon = helper.spawnWithNoFreeWill(EntityTypes.ENDER_DRAGON, 1, 1, 1);
        dragon.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200));
        check(helper, dragon.hasEffect(MobEffects.WEAKNESS), "dragon refused weakness");
        // players keep vanilla rules
        ServerPlayer p = player(helper);
        check(helper, p.addEffect(new MobEffectInstance(MobEffects.POISON, 200)), "player can't get poison (vanilla can)");
        remove(p);
        List.of(zombie, spider, wither, dragon).forEach(Entity::discard);
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void tippedArrowOnDragon(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        EnderDragon dragon = helper.spawnWithNoFreeWill(EntityTypes.ENDER_DRAGON, 1, 3, 1);
        ItemStack tipped = PotionContents.createItemStack(Items.TIPPED_ARROW, Potions.STRONG_SLOWNESS);
        Arrow arrow = new Arrow(level, dragon.getX(), dragon.getY() + 5, dragon.getZ(), tipped, null);
        ServerPlayer shooter = player(helper);
        arrow.setOwner(shooter);
        level.addFreshEntity(arrow);
        dragon.hurt(level, dragon.head, level.damageSources().arrow(arrow, shooter), 2f);
        check(helper, dragon.hasEffect(MobEffects.SLOWNESS), "tipped arrow effect not applied to the dragon");
        remove(shooter);
        arrow.discard();
        dragon.discard();
        helper.succeed();
    }

    /** 26.4: Freezing really hurts mobs that are immune to it in vanilla. */
    @GameTest(maxTicks = 400)
    public void freezingHurtsImmuneMobs(GameTestHelper helper) {
        List<Mob> mobs = new ArrayList<>();
        for (var type : List.of(EntityTypes.HUSK, EntityTypes.FROSTBITE, EntityTypes.SKELETON, EntityTypes.POLAR_BEAR)) {
            Mob mob = helper.spawnWithNoFreeWill(type, 2, 1, 2);
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN)); // no burning in daylight
            check(helper, !mob.canFreeze(), type + " should not freeze without the effect");
            check(helper, mob.addEffect(new MobEffectInstance(MobEffects.FREEZING, 1000)), type + " refused Freezing");
            check(helper, mob.canFreeze(), type + " has Freezing but can't freeze");
            mobs.add(mob);
        }
        Mob leather = helper.spawnWithNoFreeWill(EntityTypes.HUSK, 4, 1, 4);
        leather.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        leather.addEffect(new MobEffectInstance(MobEffects.FREEZING, 1000));
        helper.runAfterDelay(260, () -> {
            for (Mob mob : mobs) {
                check(helper, mob.getHealth() < mob.getMaxHealth(), mob.getType() + " took no Freezing damage");
                mob.discard();
            }
            check(helper, leather.getHealth() == leather.getMaxHealth(), "leather armor doesn't protect from Freezing");
            leather.discard();
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ spawn rules

    /** Lets a mob appear the way natural spawning does; true if the mod let it exist. */
    private static boolean spawns(GameTestHelper helper, EntityType<? extends Mob> type, EntitySpawnReason reason, BlockPos relative) {
        ServerLevel level = helper.getLevel();
        Mob mob = type.create(level, reason);
        check(helper, mob != null, "could not create " + type);
        BlockPos pos = helper.absolutePos(relative);
        mob.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        boolean added = level.addFreshEntity(mob);
        mob.discard();
        return added;
    }

    private static void setDragonDefeated(boolean value) {
        try {
            Field flag = WorldState.class.getDeclaredField("dragonDefeatedInFile");
            flag.setAccessible(true);
            flag.setBoolean(null, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(maxTicks = 200)
    public void spawnRules(GameTestHelper helper) {
        BlockPos sky = new BlockPos(1, 1, 1);
        BlockPos cave = new BlockPos(5, 1, 5);
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 3, z), Blocks.STONE);
                for (int y = 0; y < 3; y++) {
                    if (x == 3 || x == 7 || z == 3 || z == 7) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
            }
        }
        helper.runAfterDelay(40, () -> {
            check(helper, helper.getLevel().canSeeSky(helper.absolutePos(sky)), "test setup: no sky");
            check(helper, !helper.getLevel().canSeeSky(helper.absolutePos(cave)), "test setup: cave sees the sky");
            var natural = EntitySpawnReason.NATURAL;
            // before the dragon
            check(helper, !spawns(helper, EntityTypes.CREEPER, natural, sky), "creeper spawned under the sky");
            check(helper, spawns(helper, EntityTypes.CREEPER, natural, cave), "creeper refused in a cave");
            check(helper, spawns(helper, EntityTypes.CREEPER, EntitySpawnReason.SPAWN_ITEM_USE, sky), "creeper spawn egg refused");
            check(helper, spawns(helper, EntityTypes.FROSTBITE, natural, sky), "frostbite refused before the dragon");
            for (var never : List.of(EntityTypes.VILLAGER, EntityTypes.WITCH, EntityTypes.PHANTOM, EntityTypes.PILLAGER)) {
                check(helper, !spawns(helper, never, EntitySpawnReason.COMMAND, cave), never + " could spawn");
            }
            // after the dragon (all within one tick, so parallel tests don't notice)
            setDragonDefeated(true);
            try {
                for (var type : List.of(EntityTypes.ZOMBIE, EntityTypes.STRAY, EntityTypes.FROSTBITE, EntityTypes.ENDERMAN)) {
                    check(helper, !spawns(helper, type, natural, sky), type + " spawned on the surface after the dragon");
                    check(helper, spawns(helper, type, natural, cave), type + " refused in a cave after the dragon");
                }
                check(helper, spawns(helper, EntityTypes.WITHER, EntitySpawnReason.TRIGGERED, sky), "wither refused");
                check(helper, spawns(helper, EntityTypes.COW, natural, sky), "cow refused");
                // a surface zombie freezing into a frostbite must not vanish
                Zombie zombie = EntityTypes.ZOMBIE.create(helper.getLevel(), EntitySpawnReason.COMMAND);
                BlockPos at = helper.absolutePos(sky);
                zombie.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
                helper.getLevel().addFreshEntity(zombie);
                Mob converted = zombie.convertTo(EntityTypes.FROSTBITE, ConversionParams.single(zombie, true, true), m -> { });
                check(helper, converted != null && helper.getLevel().getEntity(converted.getUUID()) == converted,
                        "zombie vanished when turning into a frostbite");
                converted.discard();
            } finally {
                setDragonDefeated(false);
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void dragonDeathIsRemembered(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = player(helper);
        EnderDragon dragon = helper.spawnWithNoFreeWill(EntityTypes.ENDER_DRAGON, 1, 3, 1);
        check(helper, !WorldState.isDragonDefeated(level.getServer()), "dragon already defeated");
        dragon.hurt(level, dragon.head, level.damageSources().playerAttack(p), 100000f);
        boolean defeated = WorldState.isDragonDefeated(level.getServer());
        dragon.discard();
        remove(p);
        boolean fileWritten;
        try { // undo for the other tests, and for the next test run in the same folder
            fileWritten = Files.deleteIfExists(level.getServer().getWorldPath(LevelResource.ROOT)
                    .resolve("data/survivaltweaks/world_state.properties"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        setDragonDefeated(false);
        level.getServer().globalAttachments().removeAttached(WorldState.DRAGON_DEFEATED_ATTACHMENT);
        check(helper, defeated, "killing the dragon was not noticed");
        check(helper, fileWritten, "world_state.properties was not written");
        helper.succeed();
    }

    // ------------------------------------------------------------------ world data

    @GameTest
    public void gamerulesOff(GameTestHelper helper) {
        var rules = helper.getLevel().getGameRules();
        for (var rule : List.of(GameRules.SPAWN_PATROLS, GameRules.SPAWN_WANDERING_TRADERS, GameRules.RAIDS, GameRules.SPAWN_PHANTOMS)) {
            check(helper, !rules.get(rule), rule + " is on");
        }
        helper.succeed();
    }

    @GameTest
    public void structuresNeverGenerate(GameTestHelper helper) {
        var sets = helper.getLevel().registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        for (String id : List.of("villages", "pillager_outposts", "woodland_mansions", "swamp_huts")) {
            var placement = sets.getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Identifier.withDefaultNamespace(id))).value().placement();
            for (int x = -400; x < 400; x++) {
                check(helper, !placement.applyAdditionalChunkRestrictions(x, x * 31, 12345L), id + " can still generate");
            }
        }
        helper.succeed();
    }

    private static Map<Item, Integer> roll(GameTestHelper helper, String table, int times) {
        ServerLevel level = helper.getLevel();
        var loot = level.getServer().reloadableRegistries().getLootTable(
                ResourceKey.create(Registries.LOOT_TABLE, Identifier.withDefaultNamespace(table)));
        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, helper.absoluteVec(new Vec3(1, 1, 1)))
                .create(LootContextParamSets.CHEST);
        Map<Item, Integer> hits = new HashMap<>();
        for (int i = 0; i < times; i++) {
            for (ItemStack stack : loot.getRandomItems(params)) {
                hits.merge(stack.getItem(), 1, Integer::sum);
            }
        }
        return hits;
    }

    @GameTest
    public void themedLoot(GameTestHelper helper) {
        var end = roll(helper, "chests/end_city_treasure", 200);
        check(helper, end.getOrDefault(Items.PHANTOM_MEMBRANE, 0) > 80, "too few membranes in end cities: " + end);
        check(helper, end.getOrDefault(Items.ENCHANTED_BOOK, 0) > 50, "too few books in end cities: " + end);
        check(helper, end.getOrDefault(Items.NETHERITE_SCRAP, 0) > 0, "no scrap in end cities: " + end);
        var igloo = roll(helper, "chests/igloo_chest", 200);
        check(helper, igloo.getOrDefault(Items.ENCHANTED_BOOK, 0) > 50, "too few books in igloos: " + igloo);
        check(helper, igloo.getOrDefault(Items.MUSIC_DISC_FLURRY, 0) > 20, "26.4's igloo music disc is missing: " + igloo);
        var mine = roll(helper, "chests/abandoned_mineshaft", 200);
        check(helper, mine.getOrDefault(Items.ENCHANTED_BOOK, 0) > 50, "too few books in mineshafts: " + mine);
        var camp = roll(helper, "chests/abandoned_camp_secret_chest", 200);
        check(helper, !camp.isEmpty(), "campsite secret chest is empty");
        helper.succeed();
    }

    @GameTest
    public void itemProperties(GameTestHelper helper) {
        for (Item item : List.of(Items.NETHERITE_SWORD, Items.NETHERITE_CHESTPLATE, Items.ELYTRA)) {
            check(helper, item.components().has(DataComponents.UNBREAKABLE), item + " can break");
        }
        check(helper, !Items.DIAMOND_SWORD.components().has(DataComponents.UNBREAKABLE), "diamond sword is unbreakable");
        // 26.4's Potions of Freezing are ordinary potion items, so they stack too
        for (Item item : List.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION)) {
            check(helper, PotionContents.createItemStack(item, Potions.FREEZING).getMaxStackSize() == 16, item + " doesn't stack to 16");
        }
        check(helper, Items.COOKED_BEEF.getDefaultMaxStackSize() == 1, "steak stacks");
        check(helper, Items.COD.getDefaultMaxStackSize() == 64, "cod doesn't stack");
        helper.succeed();
    }
}
