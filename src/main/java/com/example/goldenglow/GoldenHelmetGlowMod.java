package com.example.goldenglow;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class GoldenHelmetGlowMod implements ModInitializer {

    public static final String MOD_ID = "golden-helmet-glow";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static final int LIGHT_LEVEL = 15;
    // Флаги обновления блока: 2 = отправить изменение клиентам, 1 = уведомить соседние блоки
    private static final int BLOCK_UPDATE_FLAGS = 3;

    // UUID игрока -> позиция, где сейчас стоит наш световой блок
    private final Map<UUID, BlockPos> activeLights = new HashMap<>();
    // UUID игрока -> последняя позиция ног, чтобы понимать, что игрок сдвинулся
    private final Map<UUID, BlockPos> lastFeetPos = new HashMap<>();

    @Override
    public void onInitialize() {
        LOGGER.info("Golden Helmet Glow загружен — золотой шлем теперь светит как факел");

        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);

        // Убираем свет, если игрок вышел с сервера, чтобы не оставлять "висящие" блоки света
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            UUID id = player.getUUID();
            removeLightFor(id, (ServerLevel) player.level());
            lastFeetPos.remove(id);
        });
    }

    private void onServerTick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            updatePlayerLight(player);
        }
    }

    private void updatePlayerLight(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        UUID id = player.getUUID();

        ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        boolean wearingGoldenHelmet = helmet.is(Items.GOLDEN_HELMET);

        BlockPos feetPos = player.blockPosition();
        BlockPos previousLightPos = activeLights.get(id);

        if (!wearingGoldenHelmet) {
            // Шлем сняли/не надет — убираем старый свет, если он был
            if (previousLightPos != null) {
                clearLightBlock(level, previousLightPos);
                activeLights.remove(id);
            }
            lastFeetPos.remove(id);
            return;
        }

        BlockPos previousFeetPos = lastFeetPos.get(id);
        boolean moved = previousFeetPos == null || !previousFeetPos.equals(feetPos);

        if (moved) {
            lastFeetPos.put(id, feetPos);
            if (previousLightPos != null) {
                clearLightBlock(level, previousLightPos);
                activeLights.remove(id);
            }
            placeLightNearPlayer(level, feetPos, id);
        } else if (previousLightPos == null) {
            // Игрок стоит на месте, но в прошлый раз не нашлось свободного места
            // (например, все кандидаты были заняты дверью) — пробуем ещё раз.
            placeLightNearPlayer(level, feetPos, id);
        }
    }

    private void placeLightNearPlayer(ServerLevel level, BlockPos feetPos, UUID playerId) {
        BlockPos[] candidates = {
                feetPos.above(),
                feetPos,
                feetPos.above(2)
        };

        for (BlockPos candidate : candidates) {
            if (placeLightIfPossible(level, candidate, playerId)) {
                return;
            }
        }
    }

    private boolean placeLightIfPossible(ServerLevel level, BlockPos pos, UUID playerId) {
        BlockState current = level.getBlockState(pos);
        // Ставим свет только в настоящий воздух, чтобы никогда не ломать
        // существующие блоки (траву, рельсы, лестницы, воду, двери и т.д.)
        if (current.isAir()) {
            BlockState lightState = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT_LEVEL);
            level.setBlock(pos, lightState, BLOCK_UPDATE_FLAGS);
            activeLights.put(playerId, pos);
            return true;
        }
        return false;
    }

    private void clearLightBlock(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.LIGHT)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), BLOCK_UPDATE_FLAGS);
        }
    }

    private void removeLightFor(UUID playerId, ServerLevel level) {
        BlockPos pos = activeLights.remove(playerId);
        if (pos != null) {
            clearLightBlock(level, pos);
        }
    }
}