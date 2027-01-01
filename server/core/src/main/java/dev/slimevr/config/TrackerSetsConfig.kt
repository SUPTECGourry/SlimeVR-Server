package dev.slimevr.config

import io.github.axisangles.ktmath.ObjectQuaternion
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Named groups of trackers that can be swapped with each other, so that one group
 * can charge while another one is in use.
 *
 * The collections are concurrent, as the config can be saved from any thread.
 */
class TrackerSetsConfig {
	/**
	 * The set that is in use, null if there is none
	 */
	@Volatile
	var activeSetId: String? = null

	val sets: MutableList<TrackerSetConfig> = CopyOnWriteArrayList()
}

class TrackerSetConfig {
	var id: String = ""

	@Volatile
	var name: String = ""

	/**
	 * Report SlimeVR's trackers as turned off to SteamVR while this set is active
	 */
	@Volatile
	var hiddenFromSteamVR: Boolean = false

	/**
	 * Assignments of this set by unique tracker name, see [VRConfig.getTrackers]
	 */
	val trackers: MutableMap<String, TrackerSetEntry> = ConcurrentHashMap()
}

class TrackerSetEntry {
	var designation: String? = null
	var mountingOrientation: ObjectQuaternion? = null
	var mountingResetOrientation: ObjectQuaternion? = null
}
