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

/**
 * Добавляет золотому шлему механику свечения, как у факела:
 * пока шлем надет, вокруг игрока ставится невидимый источник света
 * (блок minecraft:light, уровень 15), который следует за игроком.
 *
 * ВАЖНО: начиная с версии 26.1 Minecraft поставляется без обфускации —
 * это значит, что имена классов вроде ServerPlayer / EquipmentSlot /
 * LightBlock ниже являются настоящими именами из кода Mojang, а не
 * маппингом поверх обфусцированного кода (Loom для 26.x их больше не
 * подключает). Если при сборке компилятор укажет на несовпадение имён —
 * открой актуальную документацию/исходники Minecraft 26.2 и поправь
 * импорты/названия методов по месту; сама логика (тик -> проверка шлема
 * -> постановка/снятие блока LIGHT) меняться не должна.
 */
public class GoldenHelmetGlowMod implements ModInitializer {

    public static final String MOD_ID = "golden-helmet-glow";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static final int LIGHT_LEVEL = 15;
    // Флаги обновления блока: 2 = отправить изменение клиентам, 1 = уведомить соседние блоки
    private static final int BLOCK_UPDATE_FLAGS = 3;

    // UUID игрока -> позиция, где сейчас стоит наш световой блок
    private final Map<UUID, BlockPos> activeLights = new HashMap<>();

    @Override
    public void onInitialize() {
        LOGGER.info("Golden Helmet Glow загружен — золотой шлем теперь светит как факел");

        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);

        // Убираем свет, если игрок вышел с сервера, чтобы не оставлять "висящие" блоки света
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            removeLightFor(player.getUUID(), (ServerLevel) player.level());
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

        BlockPos previousPos = activeLights.get(id);
        BlockPos currentPos = player.blockPosition();

        if (!wearingGoldenHelmet) {
            // Шлем сняли/не надет — убираем старый свет, если он был
            if (previousPos != null) {
                clearLightBlock(level, previousPos);
                activeLights.remove(id);
            }
            return;
        }

        // Шлем надет, но игрок сменил позицию — переносим свет
        if (previousPos != null && !previousPos.equals(currentPos)) {
            clearLightBlock(level, previousPos);
            activeLights.remove(id);
        }

        // Если на текущей позиции ещё нет нашего света — пытаемся поставить
        if (!activeLights.containsKey(id)) {
            placeLightIfPossible(level, currentPos, id);
        }
    }

    private void placeLightIfPossible(ServerLevel level, BlockPos pos, UUID playerId) {
        BlockState current = level.getBlockState(pos);
        // Ставим свет только в воздух, чтобы не ломать существующие блоки
        if (current.isAir()) {
            BlockState lightState = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT_LEVEL);
            level.setBlock(pos, lightState, BLOCK_UPDATE_FLAGS);
            activeLights.put(playerId, pos);
        }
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
