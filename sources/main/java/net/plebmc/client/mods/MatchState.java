package net.plebmc.client.mods;

/**
 * Works out whether a PlebNite match is running, from what every match has
 * and a lobby doesn't: the server's match timer, a squad, or a storm that
 * moves. A world border that just sits there (a lobby's, another server's)
 * is not a match.
 */
public final class MatchState {

	private Object world;
	private double firstSize = Double.NaN;
	private boolean moved;

	/**
	 * @param world  the world the player is in (a new one forgets the last match)
	 * @param storm  the storm, or null when the world has no border
	 * @param timer  the server's match timer is running
	 * @param squad  the server put the player in a squad
	 */
	public boolean update(Object world, Storm storm, boolean timer, boolean squad) {
		if (world != this.world) {
			this.world = world;
			firstSize = Double.NaN;
			moved = false;
		}
		if (world == null || storm == null || storm.size >= Storm.NO_STORM) {
			return false;
		}
		if (Double.isNaN(firstSize)) {
			firstSize = storm.size;
		}
		if (storm.shrinking() || storm.growing() || Math.abs(storm.size - firstSize) > 0.5) {
			moved = true;
		}
		return moved || timer || squad;
	}
}
