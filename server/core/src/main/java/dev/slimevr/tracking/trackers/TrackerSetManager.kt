package dev.slimevr.tracking.trackers

import dev.slimevr.config.ConfigManager
import dev.slimevr.config.TrackerConfig
import dev.slimevr.config.TrackerSetConfig
import dev.slimevr.config.TrackerSetEntry
import dev.slimevr.config.TrackerSetsConfig
import dev.slimevr.util.ann.VRServerThread
import io.eiren.util.logging.LogManager
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Handles groups of trackers which can be swapped with each other. Only the active
 * set is assigned to the body, and it follows any change made to its trackers.
 *
 * @param getTrackers Provides all the trackers known to the server
 * @param onAssignmentsChanged Called once after an operation changed assignments
 */
class TrackerSetManager(
	private val configManager: ConfigManager,
	private val getTrackers: () -> List<Tracker>,
	private val onAssignmentsChanged: () -> Unit,
) {
	private val listeners: MutableList<Runnable> = CopyOnWriteArrayList()

	private val config: TrackerSetsConfig
		get() = configManager.vrConfig.trackerSets

	val sets: List<TrackerSetConfig>
		get() = config.sets

	val activeSet: TrackerSetConfig?
		get() = config.activeSetId?.let { getSet(it) }

	/**
	 * Whether SteamVR should see SlimeVR's trackers as turned off
	 */
	val isHiddenFromSteamVR: Boolean
		get() = activeSet?.hiddenFromSteamVR == true

	/**
	 * Connected and assigned trackers which aren't in any set
	 */
	val ungroupedTrackers: List<Tracker>
		get() = getConnectedAssignedTrackers().filter { !isInAnySet(it.name) }

	fun addListener(listener: Runnable) {
		listeners.add(listener)
	}

	fun removeListener(listener: Runnable) {
		listeners.remove(listener)
	}

	fun getSet(id: String): TrackerSetConfig? = config.sets.find { it.id == id }

	/**
	 * Creates a set and makes it the active one.
	 *
	 * @param capture If true, the set takes the trackers that are connected and
	 * assigned right now, removing them from other sets. If false, the set starts
	 * empty and all trackers are unassigned.
	 * @return The new set, or null if the name isn't valid
	 */
	@VRServerThread
	fun createSet(name: String, capture: Boolean): TrackerSetConfig? {
		val validName = validateName(name) ?: return null
		val set = TrackerSetConfig()
		set.id = UUID.randomUUID().toString()
		set.name = validName

		if (capture) {
			for (tracker in getConnectedAssignedTrackers()) {
				config.sets.forEach { it.trackers.remove(tracker.name) }
				set.trackers[tracker.name] = createEntry(tracker)
			}
		}

		config.sets.add(set)
		config.activeSetId = set.id
		applySet(set, unassignUngrouped = !capture)
		LogManager.info("[TrackerSetManager] Created set \"$validName\" with ${set.trackers.size} trackers")
		return set
	}

	/**
	 * Assigns the trackers of a set and unassigns the ones of all other sets
	 *
	 * @return True if the active set changed
	 */
	@VRServerThread
	fun activateSet(id: String): Boolean {
		val set = getSet(id) ?: return false
		if (config.activeSetId == id) return false

		config.activeSetId = id
		applySet(set, unassignUngrouped = false)
		LogManager.info("[TrackerSetManager] Switched to set \"${set.name}\"")
		return true
	}

	@VRServerThread
	fun renameSet(id: String, name: String): Boolean {
		val validName = validateName(name) ?: return false
		val set = getSet(id) ?: return false
		if (set.name == validName) return false

		set.name = validName
		saveAndNotify()
		return true
	}

	/**
	 * Sets whether SteamVR sees the trackers as turned off while this set is active,
	 * even if they're on, like when they are charging
	 */
	@VRServerThread
	fun setHiddenFromSteamVR(id: String, hidden: Boolean): Boolean {
		val set = getSet(id) ?: return false
		if (set.hiddenFromSteamVR == hidden) return false

		set.hiddenFromSteamVR = hidden
		LogManager.info("[TrackerSetManager] Set \"${set.name}\" is now ${if (hidden) "hidden from" else "shown in"} SteamVR")
		saveAndNotify()
		return true
	}

	/**
	 * Deletes a set without changing any current assignment
	 */
	@VRServerThread
	fun deleteSet(id: String): Boolean {
		val set = getSet(id) ?: return false

		if (config.activeSetId == id) config.activeSetId = null
		config.sets.remove(set)
		saveAndNotify()
		return true
	}

	/**
	 * Makes the active set follow a change made to a tracker.
	 * This doesn't save the config, the caller has to.
	 */
	@VRServerThread
	fun trackerUpdated(tracker: Tracker) {
		if (!isPhysical(tracker)) return

		activeSet?.let { set ->
			if (tracker.trackerPosition != null) {
				set.trackers[tracker.name] = createEntry(tracker)
			} else {
				set.trackers.remove(tracker.name)
			}
		}
		// Trackers without a set are also shown to the user
		notifyListeners()
	}

	/**
	 * Makes the active set follow a newly saved mounting reset.
	 * This doesn't save the config, the caller has to.
	 */
	fun mountingResetSaved(tracker: Tracker) {
		activeSet?.trackers?.get(tracker.name)?.mountingResetOrientation =
			configManager.vrConfig.getTracker(tracker).mountingResetOrientation
	}

	/**
	 * A tracker reads its config before it's added to the server, so it has to be
	 * read again in case the active set changed in between.
	 */
	@VRServerThread
	fun trackerAdded(tracker: Tracker) {
		if (!isPhysical(tracker)) return

		val trackerConfig = configManager.vrConfig.getTracker(tracker)
		applyToTracker(
			tracker,
			TrackerSetEntry().apply {
				designation = trackerConfig.designation
				mountingOrientation = trackerConfig.mountingOrientation
				mountingResetOrientation = trackerConfig.mountingResetOrientation
			},
		)
		notifyListeners()
	}

	@VRServerThread
	fun trackerConnectionChanged(tracker: Tracker) {
		if (isPhysical(tracker)) notifyListeners()
	}

	private fun applySet(set: TrackerSetConfig, unassignUngrouped: Boolean) {
		val vrConfig = configManager.vrConfig
		val trackers = getTrackers().filter { isPhysical(it) }
		val usedDesignations = set.trackers.values.mapNotNullTo(HashSet()) { it.designation }

		// Unassign before assigning, so a body part never has two trackers
		val toUnassign = config.sets.flatMapTo(HashSet()) { it.trackers.keys }
		trackers.filter {
			!isInAnySet(it.name) &&
				(unassignUngrouped || it.trackerPosition?.designation in usedDesignations)
		}.mapTo(toUnassign) { it.name }
		toUnassign.removeAll(set.trackers.keys)

		for (name in toUnassign) {
			vrConfig.getTrackerByName(name).designation = null
		}
		trackers.filter { it.name in toUnassign }.forEach { applyToTracker(it, null) }

		for ((name, entry) in set.trackers) {
			// Also covers trackers that are off, they read this once they connect
			writeEntry(entry, vrConfig.getTrackerByName(name))
		}
		for (tracker in trackers) {
			set.trackers[tracker.name]?.let { applyToTracker(tracker, it) }
		}

		onAssignmentsChanged()
		saveAndNotify()
	}

	private fun applyToTracker(tracker: Tracker, entry: TrackerSetEntry?) {
		val position = entry?.designation?.let { TrackerPosition.getByDesignation(it) }
		val positionChanged = tracker.trackerPosition != position
		// This also sets the default mounting, so it has to be done first
		tracker.trackerPosition = position
		if (position == null || !tracker.allowMounting) return

		val mounting = entry.mountingOrientation?.toValue() ?: return
		if (positionChanged || tracker.resetsHandler.mountingOrientation != mounting) {
			// This clears the mounting reset, so it has to be restored after
			tracker.resetsHandler.mountingOrientation = mounting
			entry.mountingResetOrientation?.let { tracker.resetsHandler.trySetMountingReset(it.toValue()) }
		}
	}

	private fun writeEntry(entry: TrackerSetEntry, config: TrackerConfig) {
		config.designation = entry.designation
		entry.mountingOrientation?.let { config.mountingOrientation = it }
		config.mountingResetOrientation = entry.mountingResetOrientation
	}

	private fun createEntry(tracker: Tracker): TrackerSetEntry = TrackerSetEntry().apply {
		designation = tracker.trackerPosition?.designation
		if (tracker.allowMounting) {
			mountingOrientation = tracker.resetsHandler.mountingOrientation.toObject()
		}
		mountingResetOrientation = configManager.vrConfig.getTracker(tracker).mountingResetOrientation
	}

	private fun getConnectedAssignedTrackers(): List<Tracker> = getTrackers().filter {
		isPhysical(it) && it.status != TrackerStatus.DISCONNECTED && it.trackerPosition != null
	}

	private fun isInAnySet(trackerName: String): Boolean = config.sets.any { trackerName in it.trackers }

	private fun validateName(name: String): String? = name.trim().take(MAX_NAME_LENGTH).trim().ifEmpty { null }

	private fun saveAndNotify() {
		configManager.saveConfig()
		notifyListeners()
	}

	private fun notifyListeners() {
		listeners.forEach { it.run() }
	}

	companion object {
		const val MAX_NAME_LENGTH = 32

		/**
		 * Whether the tracker is one that can be put in a set. Headsets, controllers
		 * and other computed trackers can't, they always stay assigned.
		 */
		fun isPhysical(tracker: Tracker): Boolean = tracker.device != null &&
			tracker.userEditable &&
			!tracker.isInternal &&
			!tracker.isComputed &&
			!tracker.isHmd
	}
}
