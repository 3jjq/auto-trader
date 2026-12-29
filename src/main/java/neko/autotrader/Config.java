package neko.autotrader;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

/** All settings, stored in config/auto-trader.json. Every world and dimension has its own setup. */
final class Config {
	static final int MAX_WAIT = 1200;
	static final int MAX_DELAY = 20;
	static final double MAX_HEARTS = 9.5;

	private static final Logger LOGGER = LoggerFactory.getLogger("Auto Trader");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("auto-trader.json");
	private static final Config INSTANCE = load();

	/** 0 in files from before "take" could fill the inventory. */
	private int version;
	boolean repeat = true;
	boolean showMarks = true;
	boolean showStatus = true;
	/** Seconds until it looks again when there was nothing to do. */
	int waitSeconds = 30;
	/** Ticks between two actions in a container. */
	int clickDelay = 3;
	/** 0 is off. */
	double stopAtHearts = 5;
	Map<String, Setup> setups = new HashMap<>();

	private Config() {
	}

	static Config get() {
		return INSTANCE;
	}

	/** Names the world and dimension the player is in, or null outside of a world. */
	static String place(Minecraft mc) {
		if (mc.level == null) {
			return null;
		}
		String world = mc.getSingleplayerServer() != null
				? "world " + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName()
				: "server " + (mc.getCurrentServer() == null ? "unknown" : mc.getCurrentServer().ip);
		return world + " " + mc.level.dimension().identifier();
	}

	Setup setup(Minecraft mc) {
		return setups.computeIfAbsent(place(mc), key -> new Setup());
	}

	private static Config load() {
		if (Files.exists(FILE)) {
			try {
				Config loaded = GSON.fromJson(Files.readString(FILE), Config.class);
				if (loaded != null) {
					loaded.sanitize();
					return loaded;
				}
			} catch (IOException | JsonParseException e) {
				LOGGER.error("Could not read {}; keeping it as .broken and using the defaults", FILE, e);
				try {
					Files.move(FILE, FILE.resolveSibling("auto-trader.json.broken"), StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException moveError) {
					LOGGER.error("Could not set the broken file aside", moveError);
				}
			}
		}
		Config fresh = new Config();
		fresh.sanitize();
		return fresh;
	}

	private void sanitize() {
		waitSeconds = Math.clamp(waitSeconds, 5, MAX_WAIT);
		clickDelay = Math.clamp(clickDelay, 1, MAX_DELAY);
		stopAtHearts = Double.isFinite(stopAtHearts) ? Math.clamp(stopAtHearts, 0, MAX_HEARTS) : 5;
		setups = setups == null ? new HashMap<>() : new HashMap<>(setups);
		setups.values().removeIf(setup -> setup == null);
		setups.values().forEach(Setup::sanitize);
		if (version < 1) {
			// 128 was only the old default, so those now fill the inventory too.
			setups.values().stream().flatMap(setup -> setup.supplies.stream()).filter(s -> s.take == 128 && s.below == 128).forEach(s -> {
				s.take = 0;
				s.below = 64;
			});
			version = 1;
		}
	}

	void save() {
		try {
			Files.createDirectories(FILE.getParent());
			Path temp = FILE.resolveSibling("auto-trader.json.tmp");
			Files.writeString(temp, GSON.toJson(this));
			Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			LOGGER.error("Could not save {}", FILE, e);
		}
	}
}
