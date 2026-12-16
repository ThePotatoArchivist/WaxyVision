package archives.tater.waxyvision;

import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;

import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.stream.Collectors.groupingBy;

public class OverlayModels implements PreparableModelLoadingPlugin.DataLoader<Map<Block, OverlayModels.Entry>> {
    public static final String PATH = "waxyvision/overlays";
    public static final Identifier CUBE_MODEL = WaxyVision.id("cube");
    public static final Identifier STAIRS_MODEL = WaxyVision.id("stairs");
    public static final Identifier SLAB_MODEL = WaxyVision.id("slab");
    private static final Identifier NONE_MODEL = WaxyVision.id("none");
    private static final VoxelShape CUBE = Shapes.block();

    private static final Map<Identifier, List<Block>> AUTO_MODELS = HoneycombItem.WAXABLES.get().values().stream().collect(groupingBy(block -> switch(block) {
        case StairBlock _ -> STAIRS_MODEL;
        case SlabBlock _ -> SLAB_MODEL;
        case Block _ when block.defaultBlockState().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) == CUBE -> CUBE_MODEL;
        default -> NONE_MODEL;
    }));

    private CompletableFuture<List<Entry>> entries = CompletableFuture.failedFuture(new IllegalStateException("Called too early"));

    @Override
    public CompletableFuture<Map<Block, Entry>> load(PreparableReloadListener.SharedState resourceReloaderStore, Executor executor) {
        entries = CompletableFuture.supplyAsync(() -> resourceReloaderStore.resourceManager().listResources(PATH, _ -> true).entrySet().stream()
                .flatMap(entry -> {
                    var resource = entry.getValue();
                    try (var reader = resource.openAsReader(); var jsonReader = new JsonReader(reader)) {
                        var result = UnbakedEntry.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(jsonReader));
                        result.ifError(error ->
                            WaxyVision.LOGGER.error("Failed to read overlay model {}: {}", entry.getKey(), error.message())
                        );
                        return result.resultOrPartial().stream();
                    } catch (IOException e) {
                        WaxyVision.LOGGER.error("Failed to read", e);
                        return Stream.of();
                    }
                })
                .map(unbakedEntry -> {
                    var builder = new StateDefinition.Builder<Block, BlockState>(Blocks.AIR);
                    var blocks = unbakedEntry.blocks.stream()
                            .flatMap(block -> BuiltInRegistries.BLOCK.get(block).stream())
                            .map(Holder.Reference::value)
                            .toList();
                    if (blocks.isEmpty()) return null;
                    var properties = blocks.stream().flatMap(block -> block.getStateDefinition().getProperties().stream()).collect(Collectors.toSet());
                    try {
                        for (var property : properties)
                            builder.add(property);
                    } catch (IllegalArgumentException e) {
                        WaxyVision.LOGGER.error("Incompatible blockstates for overlay {}: {}", unbakedEntry.model, e.getMessage());
                        return null;
                    }
                    var definition = builder.create(Block::defaultBlockState, BlockState::new);
                    return new Entry(unbakedEntry.model, definition, blocks);
                })
                .filter(Objects::nonNull)
                .toList(),
        executor);

        return entries.thenApply(entries1 -> {
            var map = new HashMap<Block, Entry>();
            for (var entry : entries1) {
                for (var block : entry.blocks)
                    map.put(block, entry);

                var autoModelBlocks = AUTO_MODELS.get(entry.id);
                if (autoModelBlocks != null)
                    for (var block : autoModelBlocks)
                        map.putIfAbsent(block, entry);
            }
            return ImmutableMap.copyOf(map);
        });
    }

    public CompletableFuture<? extends Collection<Entry>> getEntries() {
        return entries;
    }

    public record UnbakedEntry(Identifier model, List<Identifier> blocks) {
        public static final Codec<UnbakedEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Identifier.CODEC.fieldOf("model").forGetter(UnbakedEntry::model),
                Identifier.CODEC.listOf().fieldOf("blocks").forGetter(UnbakedEntry::blocks)
        ).apply(instance, UnbakedEntry::new));
    }

    public record Entry(Identifier id, StateDefinition<Block, BlockState> definition, List<Block> blocks) {}
}
