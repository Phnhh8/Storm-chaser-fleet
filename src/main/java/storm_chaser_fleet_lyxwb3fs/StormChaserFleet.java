package storm_chaser_fleet_lyxwb3fs;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.FabricBlockSettings;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import storm_chaser_fleet_lyxwb3fs.block.ModelPartBlock;
import storm_chaser_fleet_lyxwb3fs.entity.TornadoEntity;
import storm_chaser_fleet_lyxwb3fs.entity.VehicleEntity;
import storm_chaser_fleet_lyxwb3fs.item.StormChaserDeployItem;

import java.util.List;

public class StormChaserFleet implements ModInitializer {
    public static final String MOD_ID = "storm-chaser-fleet-lyxwb3fs";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // Blocks
    public static final Block MODEL_PART_BLOCK = Registry.register(
            Registries.BLOCK,
            id("model_part"),
            new ModelPartBlock(FabricBlockSettings.copyOf(Blocks.IRON_BLOCK).nonOpaque())
    );

    // Entities
    public static final EntityType<VehicleEntity> STORM_CHASER_VEHICLE = Registry.register(
            Registries.ENTITY_TYPE,
            id("storm_chaser_vehicle"),
            FabricEntityTypeBuilder.<VehicleEntity>create(SpawnGroup.MISC, VehicleEntity::new)
                    .dimensions(EntityDimensions.fixed(2.4f, 1.8f))
                    .trackRangeBlocks(128)
                    .trackedUpdateRate(1)
                    .build()
    );

    public static final EntityType<TornadoEntity> TORNADO = Registry.register(
            Registries.ENTITY_TYPE,
            id("tornado"),
            FabricEntityTypeBuilder.<TornadoEntity>create(SpawnGroup.MISC, TornadoEntity::new)
                    .dimensions(EntityDimensions.fixed(6.0f, 32.0f))
                    .trackRangeBlocks(256)
                    .trackedUpdateRate(2)
                    .build()
    );

    // Items
    public static final Item MODEL_PART_ITEM = registerItem("model_part",
            new BlockItem(MODEL_PART_BLOCK, new Item.Settings()));

    public static final Item STORM_CHASER_FLEET_ITEM = registerItem("storm_chaser_fleet_1_0_0",
            new StormChaserDeployItem(new Item.Settings().maxCount(16)));

    public static final Item STORM_CHASER_VEHICLE_ITEM = registerItem("storm_chaser_vehicle_item",
            new StormChaserDeployItem(new Item.Settings().maxCount(1)));

    public static final List<Item> TORNADO_SUMMONERS = List.of(
            registerItem("tornado_f1_summoner", new Item(new Item.Settings().maxCount(16))),
            registerItem("tornado_f2_summoner", new Item(new Item.Settings().maxCount(16))),
            registerItem("tornado_f3_summoner", new Item(new Item.Settings().maxCount(16))),
            registerItem("tornado_f4_summoner", new Item(new Item.Settings().maxCount(16))),
            registerItem("tornado_f5_summoner", new Item(new Item.Settings().maxCount(16)))
    );

    @Override
    public void onInitialize() {
        LOGGER.info("[{}] Loading Storm Chaser Fleet core systems...", MOD_ID);

        registerPlayerJoinFunctions();
        registerBlockPlacementHook();
        registerDebugCommands();

        LOGGER.info("[{}] Registered vehicle, F1-F5 tornado summoners, and deploy tools.", MOD_ID);
    }

    private void registerPlayerJoinFunctions() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity player = handler.player;
            ServerCommandSource source = server.getCommandSource()
                    .withEntity(player)
                    .withLevel(4)
                    .withSilent();

            runModFunction(server, source, "give_recipe_on_join");
            runModFunction(server, source, "unlock_recipes");
        });
    }

    private void registerBlockPlacementHook() {
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient || !(world instanceof ServerWorld serverWorld)) {
                return ActionResult.PASS;
            }

            Item held = player.getStackInHand(hand).getItem();
            int fLevel = getTornadoLevelFromSummoner(held);
            if (fLevel > 0) {
                BlockPos targetPos = hitResult.getBlockPos().offset(hitResult.getSide());
                Vec3d spawnPos = Vec3d.ofBottomCenter(targetPos);
                spawnTornado(serverWorld, spawnPos, fLevel);

                if (!player.getAbilities().creativeMode) {
                    player.getStackInHand(hand).decrement(1);
                }
                return ActionResult.SUCCESS;
            }

            if (held == STORM_CHASER_VEHICLE_ITEM) {
                BlockPos targetPos = hitResult.getBlockPos().offset(hitResult.getSide());
                spawnVehicle(serverWorld, Vec3d.ofBottomCenter(targetPos), player.getYaw());

                if (!player.getAbilities().creativeMode) {
                    player.getStackInHand(hand).decrement(1);
                }
                return ActionResult.SUCCESS;
            }

            return ActionResult.PASS;
        });
    }

    private void registerDebugCommands() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("stormfleet")
                        .requires(src -> src.hasPermissionLevel(2))
                        .then(CommandManager.literal("tornado")
                                .then(CommandManager.argument("level", IntegerArgumentType.integer(1, 5))
                                        .executes(ctx -> {
                                            int level = IntegerArgumentType.getInteger(ctx, "level");
                                            ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                            spawnTornado(ctx.getSource().getWorld(), player.getPos(), level);
                                            ctx.getSource().sendFeedback(
                                                    () -> Text.literal("Spawned F" + level + " tornado."),
                                                    true
                                            );
                                            return 1;
                                        })))
                        .then(CommandManager.literal("vehicle")
                                .executes(ctx -> {
                                    ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                    spawnVehicle(ctx.getSource().getWorld(), player.getPos(), player.getYaw());
                                    ctx.getSource().sendFeedback(
                                            () -> Text.literal("Deployed Storm Chaser vehicle."),
                                            true
                                    );
                                    return 1;
                                })))
        );
    }

    public static void spawnTornado(ServerWorld world, Vec3d pos, int level) {
        int clampedLevel = Math.max(1, Math.min(5, level));
        TornadoEntity tornado = TORNADO.create(world);
        if (tornado == null) return;

        tornado.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0.0f, 0.0f);
        // Nếu TornadoEntity có phương thức setIntensity/setLevel thì gọi ở đây
        world.spawnEntity(tornado);
        LOGGER.debug("Spawned F{} tornado at {}", clampedLevel, pos);
    }

    public static void spawnVehicle(ServerWorld world, Vec3d pos, float yaw) {
        VehicleEntity vehicle = STORM_CHASER_VEHICLE.create(world);
        if (vehicle == null) return;

        vehicle.refreshPositionAndAngles(pos.x, pos.y, pos.z, yaw, 0.0f);
        world.spawnEntity(vehicle);
    }

    public static int getTornadoLevelFromSummoner(Item item) {
        int idx = TORNADO_SUMMONERS.indexOf(item);
        return idx >= 0 ? idx + 1 : 0;
    }

    private static void runModFunction(net.minecraft.server.MinecraftServer server,
                                       ServerCommandSource source,
                                       String functionName) {
        Identifier fnId = Identifier.of(MOD_ID, functionName);
        server.getCommandFunctionManager()
                .getFunction(fnId)
                .ifPresent(fn -> server.getCommandFunctionManager().execute(fn, source));
    }

    private static Item registerItem(String path, Item item) {
        return Registry.register(Registries.ITEM, id(path), item);
    }

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    public record BlockPlacement(BlockState state, BlockPos pos) {}
}
