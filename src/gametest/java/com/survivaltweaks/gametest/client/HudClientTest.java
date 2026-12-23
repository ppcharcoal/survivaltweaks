package com.survivaltweaks.gametest.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Starts the real game, opens a world and takes screenshots of the HUD:
 * armor on the right (7.5 icons, half icon mirrored), on a horse, and under water.
 * Run with `./gradlew runClientGameTest`; pictures land in
 * build/run/clientGameTest/screenshots.
 */
public class HudClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().getClientLevel().waitForChunksRender();
            var server = world.getServer();
            for (String command : new String[]{
                    "gamemode survival @a", "time set noon",
                    "item replace entity @a armor.chest with minecraft:iron_chestplate",
                    "item replace entity @a armor.head with minecraft:leather_helmet",
                    "effect give @a minecraft:resistance infinite 4 true"}) {
                server.runCommand(command);
            }
            context.waitTicks(20);
            context.takeScreenshot("hud_1_armor");
            server.runCommand("execute at @p run summon minecraft:horse ~ ~ ~ {Tame:1b,NoAI:1b,Tags:[\"hud\"]}");
            server.runCommand("ride @p mount @e[type=minecraft:horse,tag=hud,limit=1]");
            context.waitTicks(20);
            context.takeScreenshot("hud_2_horse");
            server.runCommand("ride @p dismount");
            server.runCommand("kill @e[type=minecraft:horse]");
            server.runCommand("execute at @p run fill ~-2 ~ ~-2 ~2 ~4 ~2 minecraft:water");
            context.waitTicks(60);
            context.takeScreenshot("hud_3_water");
        }
    }
}
