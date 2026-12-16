package archives.tater.waxyvision.datagen;

import archives.tater.waxyvision.WaxyVision;

import net.fabricmc.fabric.api.datagen.v1.DataGeneratorEntrypoint;
import net.fabricmc.fabric.api.datagen.v1.FabricDataGenerator;

import org.jspecify.annotations.Nullable;

public class WaxyVisionDataGenerator implements DataGeneratorEntrypoint {
	@Override
	public @Nullable String getEffectiveModId() {
		return WaxyVision.MOD_ID;
	}

	@Override
	public void onInitializeDataGenerator(FabricDataGenerator fabricDataGenerator) {
		var pack = fabricDataGenerator.createPack();
		pack.addProvider(OverlayModelGenerator::new);
		pack.addProvider(ModelGenerator::new);
		pack.addProvider(LangGenerator::new);
	}
}
