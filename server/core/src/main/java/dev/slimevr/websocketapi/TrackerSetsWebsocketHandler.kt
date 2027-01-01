package dev.slimevr.websocketapi

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import dev.slimevr.VRServer
import dev.slimevr.bridge.ISteamVRBridge
import dev.slimevr.tracking.trackers.Tracker
import dev.slimevr.tracking.trackers.TrackerPosition
import io.eiren.util.logging.LogManager
import org.java_websocket.WebSocket
import solarxr_protocol.datatypes.BodyPart

/**
 * Lets the GUI manage tracker sets with JSON text messages. This isn't part of the
 * SolarXR protocol, which ignores text messages.
 */
class TrackerSetsWebsocketHandler(
	private val server: VRServer,
	private val getConnections: () -> Collection<WebSocket>,
) {
	private val mapper = ObjectMapper()
	private val manager = server.trackerSetManager

	init {
		manager.addListener(::broadcastState)
	}

	fun onMessage(conn: WebSocket, json: ObjectNode) {
		val id = json.path("id").asText("")
		val name = json.path("name").asText("")
		val action: () -> Unit = when (val actionName = json.path("action").asText("")) {
			"get" -> {
				{
					conn.getAttachment<WebsocketConnection>()?.trackerSetsSubscribed = true
					send(conn, createState())
				}
			}

			"create" -> {
				{ manager.createSet(name, json.path("capture").asBoolean(false)) }
			}

			"activate" -> {
				{ manager.activateSet(id) }
			}

			"rename" -> {
				{ manager.renameSet(id, name) }
			}

			"set_hidden_from_steamvr" -> {
				{ manager.setHiddenFromSteamVR(id, json.path("hidden").asBoolean(false)) }
			}

			"delete" -> {
				{ manager.deleteSet(id) }
			}

			else -> {
				LogManager.warning("[WebSocket] Unknown tracker sets action \"$actionName\"")
				return
			}
		}
		server.queueTask(action)
	}

	private fun broadcastState() {
		val subscribed = getConnections().filter {
			it.getAttachment<WebsocketConnection>()?.trackerSetsSubscribed == true
		}
		if (subscribed.isEmpty()) return

		val state = createState()
		subscribed.forEach { send(it, state) }
	}

	private fun send(conn: WebSocket, message: String) {
		conn.getAttachment<WebsocketConnection>()?.send(message)
	}

	private fun createState(): String {
		val message = mapper.createObjectNode()
		message.put("type", MESSAGE_TYPE)
		message.put("activeSetId", manager.activeSet?.id)
		message.put("steamVRSupported", server.getVRBridge { it is ISteamVRBridge } != null)

		val liveTrackers = server.allTrackers.associateBy { it.name }
		val sets = message.putArray("sets")
		for (set in manager.sets) {
			val setNode = sets.addObject()
			setNode.put("id", set.id)
			setNode.put("name", set.name)
			setNode.put("hiddenFromSteamVR", set.hiddenFromSteamVR)
			val trackers = setNode.putArray("trackers")
			set.trackers
				.map { (name, entry) ->
					Triple(name, entry.designation?.let { TrackerPosition.getByDesignation(it) }, liveTrackers[name])
				}
				.sortedWith(compareBy({ it.second }, { it.first }))
				.forEach { (name, position, tracker) -> addTracker(trackers, name, position, tracker) }
		}

		val ungrouped = message.putArray("ungrouped")
		manager.ungroupedTrackers.forEach { addTracker(ungrouped, it.name, it.trackerPosition, it) }

		return message.toString()
	}

	private fun addTracker(array: ArrayNode, name: String, position: TrackerPosition?, tracker: Tracker?) {
		val node = array.addObject()
		node.put("name", name)
		node.put("bodyPart", position?.bodyPart ?: BodyPart.NONE)
		node.put("deviceId", tracker?.device?.id)
		node.put("trackerNum", tracker?.trackerNum)
	}

	companion object {
		const val MESSAGE_TYPE = "tracker_sets"
	}
}
