package neko.autotrader;

/** Tells which steps are set up and what is missing. A step nobody touched is simply left out. */
final class Checks {
	private Checks() {
	}

	/** What the step still needs, "" if it is ready, or null if it is not used. */
	static String missing(Setup s, Trader.Step step) {
		return switch (step) {
			case PICK_UP -> s.supplies.isEmpty() && s.supplySpots.isEmpty() ? null
					: s.supplies.isEmpty() ? "items" : s.supplySpots.isEmpty() ? "a container" : "";
			case TRADE -> s.villagers.isEmpty() ? null
					: s.villagers.stream().flatMap(v -> v.trades.stream()).noneMatch(t -> t.on) ? "a trade" : "";
			case CRAFT -> s.crafts.isEmpty() ? null
					: s.table == null && s.crafts.stream().anyMatch(c -> !c.small) ? "a table" : "";
			case STORE -> s.stores.isEmpty() && s.storeSpots.isEmpty() ? null
					: s.storeSpots.isEmpty() ? "a container" : s.stores.isEmpty() && !(s.storeCrafted && !s.crafts.isEmpty()) ? "items" : "";
		};
	}

	/** Why it cannot start, or null if it can. */
	static String firstProblem(Setup setup) {
		boolean any = false;
		for (Trader.Step step : Trader.Step.values()) {
			String missing = missing(setup, step);
			if (missing != null && !missing.isEmpty()) {
				return step.label + " still needs " + missing + ".";
			}
			any |= missing != null;
		}
		return any ? null : "Set up at least one step first.";
	}
}
