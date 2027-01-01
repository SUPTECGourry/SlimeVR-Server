package dev.slimevr.unit

import dev.slimevr.config.ConfigManager
import dev.slimevr.tracking.trackers.Device
import dev.slimevr.tracking.trackers.DeviceOrigin
import dev.slimevr.tracking.trackers.Tracker
import dev.slimevr.tracking.trackers.TrackerPosition
import dev.slimevr.tracking.trackers.TrackerSetManager
import dev.slimevr.tracking.trackers.TrackerStatus
import dev.slimevr.tracking.trackers.udp.IMUType
import io.github.axisangles.ktmath.Quaternion
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackerSetTests {
	@TempDir
	lateinit var tempDir: Path

	private lateinit var configManager: ConfigManager
	private lateinit var manager: TrackerSetManager
	private val trackers = mutableListOf<Tracker>()
	private var changes = 0

	private val chest = TrackerPosition.CHEST
	private val hip = TrackerPosition.HIP
	private val leftMounting = Quaternion.SLIMEVR.LEFT
	private val rightMounting = Quaternion.SLIMEVR.RIGHT

	@BeforeEach
	fun setup() {
		configManager = loadConfig()
		configManager.vrConfig.resetsConfig.saveMountingReset = true
		manager = TrackerSetManager(configManager, { trackers.toList() }) { changes++ }
	}

	private fun loadConfig() = ConfigManager(tempDir.resolve("vrconfig.yml").toString()).apply { loadConfig() }

	private fun mkTracker(name: String, position: TrackerPosition? = null, isHmd: Boolean = false) = Tracker(
		Device(DeviceOrigin.UDP),
		trackers.size,
		name,
		trackerPosition = position,
		trackerNum = 0,
		hasRotation = true,
		hasPosition = isHmd,
		userEditable = true,
		isComputed = isHmd,
		isHmd = isHmd,
		imuType = if (isHmd) null else IMUType.UNKNOWN,
		allowReset = true,
		allowMounting = !isHmd,
		trackRotDirection = false,
	).also {
		it.status = TrackerStatus.OK
		it.resetsHandler.readResetConfig(configManager.vrConfig.resetsConfig)
		trackers.add(it)
		configManager.vrConfig.writeTrackerConfig(it)
	}

	/**
	 * What the server does when the user assigns a tracker
	 */
	private fun assign(tracker: Tracker, position: TrackerPosition?, mounting: Quaternion? = null) {
		tracker.trackerPosition = position
		mounting?.let { tracker.resetsHandler.mountingOrientation = it }
		configManager.vrConfig.writeTrackerConfig(tracker)
		manager.trackerUpdated(tracker)
	}

	private fun designation(name: String) = configManager.vrConfig.getTrackers()[name]?.designation

	@Test
	fun captureTakesConnectedAssignedTrackers() {
		mkTracker("a1", chest)
		mkTracker("unassigned")
		mkTracker("off", hip).status = TrackerStatus.DISCONNECTED
		mkTracker("hmd", TrackerPosition.HEAD, isHmd = true)
		assertEquals(listOf("a1"), manager.ungroupedTrackers.map { it.name })

		val set = assertNotNull(manager.createSet("  Set A ", true))
		assertEquals("Set A", set.name)
		assertEquals(setOf("a1"), set.trackers.keys)
		assertEquals(set.id, manager.activeSet?.id)
		assertTrue(manager.ungroupedTrackers.isEmpty())

		// Capturing again moves the tracker
		val other = assertNotNull(manager.createSet("Set B", true))
		assertTrue(set.trackers.isEmpty())
		assertEquals(setOf("a1"), other.trackers.keys)
	}

	@Test
	fun blankNameIsRejected() {
		assertNull(manager.createSet("   ", true))
		val set = manager.createSet("x".repeat(50), false)!!
		assertEquals(TrackerSetManager.MAX_NAME_LENGTH, set.name.length)
		assertFalse(manager.renameSet(set.id, " "))
		assertTrue(manager.renameSet(set.id, "New"))
		assertEquals("New", set.name)
	}

	@Test
	fun swappingRestoresAssignmentsAndMounting() {
		val hmd = mkTracker("hmd", TrackerPosition.HEAD, isHmd = true)
		val a1 = mkTracker("a1")
		val a2 = mkTracker("a2")
		val b1 = mkTracker("b1")

		val setA = manager.createSet("A", true)!!
		assign(a1, chest, leftMounting)
		assign(a2, hip, rightMounting)
		val mountingReset = Quaternion.SLIMEVR.FRONT_LEFT
		configManager.vrConfig.getTracker(a1).mountingResetOrientation = mountingReset.toObject()
		manager.mountingResetSaved(a1)

		val setB = manager.createSet("B", false)!!
		assertNull(a1.trackerPosition)
		assertNull(a2.trackerPosition)
		assertEquals(2, setA.trackers.size)
		assign(b1, chest, rightMounting)

		changes = 0
		assertTrue(manager.activateSet(setA.id))
		assertFalse(manager.activateSet(setA.id))
		assertEquals(1, changes)
		assertEquals(chest, a1.trackerPosition)
		assertEquals(leftMounting, a1.resetsHandler.mountingOrientation)
		assertEquals(mountingReset, a1.resetsHandler.mountRotFix)
		assertEquals(hip, a2.trackerPosition)
		assertEquals(rightMounting, a2.resetsHandler.mountingOrientation)
		assertNull(b1.trackerPosition)
		assertNull(designation("b1"))

		assertTrue(manager.activateSet(setB.id))
		assertNull(a1.trackerPosition)
		assertNull(a2.trackerPosition)
		assertEquals(chest, b1.trackerPosition)
		assertEquals(rightMounting, b1.resetsHandler.mountingOrientation)

		assertEquals(TrackerPosition.HEAD, hmd.trackerPosition)
		assertEquals(TrackerPosition.HEAD.designation, designation("hmd"))
	}

	@Test
	fun offlineTrackersAreAssignedOnceTheyConnect() {
		val a1 = mkTracker("a1", chest)
		val setA = manager.createSet("A", true)!!
		assign(a1, chest, leftMounting)
		val b1 = mkTracker("b1")
		val setB = manager.createSet("B", false)!!
		assign(b1, chest)

		// Set A was never seen since the server started
		trackers.remove(a1)
		configManager.saveConfig()
		configManager = loadConfig()
		manager = TrackerSetManager(configManager, { trackers.toList() }) { changes++ }

		manager.activateSet(setA.id)
		assertEquals(chest.designation, designation("a1"))
		assertEquals(leftMounting, configManager.vrConfig.getTrackers()["a1"]?.mountingOrientation?.toValue())
		assertNull(designation("b1"))

		// Read its config while set A was active, added after switching to set B
		val late = mkTracker("a1", chest)
		trackers.remove(late)
		manager.activateSet(setB.id)
		trackers.add(late)
		manager.trackerAdded(late)
		assertNull(late.trackerPosition)
		assertEquals(chest, b1.trackerPosition)
	}

	@Test
	fun activeSetFollowsEdits() {
		val a1 = mkTracker("a1", chest)
		val setA = manager.createSet("A", true)!!

		assign(a1, hip)
		assertEquals(hip.designation, setA.trackers["a1"]?.designation)
		assign(a1, null)
		assertTrue(setA.trackers.isEmpty())
	}

	@Test
	fun ungroupedTrackerOnlyGivesWayToTheSetWhenTheyConflict() {
		mkTracker("a1", chest)
		val setA = manager.createSet("A", true)!!
		manager.createSet("B", false)
		val conflicting = mkTracker("new1", chest)
		val other = mkTracker("new2", hip)

		manager.activateSet(setA.id)
		assertNull(conflicting.trackerPosition)
		assertEquals(hip, other.trackerPosition)
	}

	@Test
	fun deletingKeepsAssignments() {
		val a1 = mkTracker("a1", chest)
		val setA = manager.createSet("A", true)!!
		val setB = manager.createSet("B", false)!!
		manager.activateSet(setA.id)

		assertTrue(manager.deleteSet(setB.id))
		assertEquals(setA.id, manager.activeSet?.id)
		assertTrue(manager.deleteSet(setA.id))
		assertNull(manager.activeSet)
		assertEquals(chest, a1.trackerPosition)
		assertFalse(manager.deleteSet(setA.id))

		// Not in a set, so nothing may change it when it's added
		manager.trackerAdded(a1)
		assertEquals(chest, a1.trackerPosition)
	}

	@Test
	fun configRoundTrip() {
		val a1 = mkTracker("udp:/00:11:22:33:44:55/0", chest)
		val setA = manager.createSet("Set: \"A\" é", true)!!
		assign(a1, chest, leftMounting)
		configManager.vrConfig.getTracker(a1).mountingResetOrientation = rightMounting.toObject()
		manager.mountingResetSaved(a1)
		configManager.saveConfig()

		val loaded = loadConfig().vrConfig.trackerSets
		assertEquals(setA.id, loaded.activeSetId)
		val set = loaded.sets.single()
		assertEquals(setA.id, set.id)
		assertEquals(setA.name, set.name)
		val entry = assertNotNull(set.trackers["udp:/00:11:22:33:44:55/0"])
		assertEquals(chest.designation, entry.designation)
		assertEquals(leftMounting, entry.mountingOrientation?.toValue())
		assertEquals(rightMounting, entry.mountingResetOrientation?.toValue())
	}

	@Test
	fun configWithoutSetsLoads() {
		tempDir.resolve("vrconfig.yml").writeText(
			"modelVersion: \"15\"\ntrackers:\n  a1:\n    designation: \"body:chest\"\nknownDevices: []\n",
		)
		val loaded = loadConfig().vrConfig
		assertEquals("body:chest", loaded.getTrackers()["a1"]?.designation)
		assertTrue(loaded.trackerSets.sets.isEmpty())
		assertNull(loaded.trackerSets.activeSetId)
	}

	@Test
	fun hidingFromSteamVRFollowsTheActiveSet() {
		assertFalse(manager.isHiddenFromSteamVR)
		val a1 = mkTracker("a1", chest)
		val setA = manager.createSet("A", true)!!
		val setB = manager.createSet("B", false)!!

		assertTrue(manager.setHiddenFromSteamVR(setA.id, true))
		assertFalse(manager.setHiddenFromSteamVR(setA.id, true))
		assertFalse(manager.setHiddenFromSteamVR("missing", true))
		assertFalse(manager.isHiddenFromSteamVR)

		manager.activateSet(setA.id)
		assertTrue(manager.isHiddenFromSteamVR)
		assertEquals(chest, a1.trackerPosition)
		manager.activateSet(setB.id)
		assertFalse(manager.isHiddenFromSteamVR)
		manager.activateSet(setA.id)

		val reloaded = TrackerSetManager(loadConfig(), { emptyList() }) {}
		assertTrue(reloaded.isHiddenFromSteamVR)
		assertEquals(listOf(true, false), reloaded.sets.map { it.hiddenFromSteamVR })

		manager.deleteSet(setA.id)
		assertFalse(manager.isHiddenFromSteamVR)
	}
}
