import { useEffect } from 'react';
import { atom, useAtomValue, useSetAtom } from 'jotai';
import {
  BodyPart,
  ResetResponseT,
  ResetStatus,
  ResetType,
  RpcMessage,
} from 'solarxr-protocol';
import { connectedTrackersAtom, FlatDeviceTracker } from '@/store/app-store';
import { JSONPacket, useWebsocketAPI } from './websocket-api';

export const TRACKER_SET_NAME_MAX_LENGTH = 32;

const PACKET_TYPE = 'tracker_sets';

export interface TrackerSetEntry {
  /** Unique name of the tracker in the server config */
  name: string;
  bodyPart: BodyPart;
  /** The ids are null when the server hasn't seen the tracker since it started */
  deviceId: number | null;
  trackerNum: number | null;
}

export interface TrackerSet {
  id: string;
  name: string;
  /** SteamVR sees the trackers as turned off while this set is active */
  hiddenFromSteamVR: boolean;
  trackers: TrackerSetEntry[];
}

export interface TrackerSetsState {
  type: typeof PACKET_TYPE;
  activeSetId: string | null;
  steamVRSupported: boolean;
  sets: TrackerSet[];
  /** Trackers that are on and assigned, but not in any set */
  ungrouped: TrackerSetEntry[];
}

type TrackerSetsAction =
  | { action: 'get' }
  | { action: 'create'; name: string; capture: boolean }
  | { action: 'activate'; id: string }
  | { action: 'rename'; id: string; name: string }
  | { action: 'set_hidden_from_steamvr'; id: string; hidden: boolean }
  | { action: 'delete'; id: string };

/** Null until the server answers. It stays null if the server doesn't support sets */
export const trackerSetsAtom = atom<TrackerSetsState | null>(null);

/** Set that was just swapped to, until the user does a full reset or dismisses it */
export const swappedSetIdAtom = atom<string | null>(null);

const updateTrackerSetsAtom = atom(null, (get, set, state: TrackerSetsState) => {
  const previous = get(trackerSetsAtom);
  set(trackerSetsAtom, state);

  if (!previous || previous.activeSetId === state.activeSetId) return;
  // A set that was just created has nothing to put on yet
  const existed = previous.sets.some(({ id }) => id === state.activeSetId);
  set(swappedSetIdAtom, existed ? state.activeSetId : null);
});

function findTracker(trackers: FlatDeviceTracker[], entry: TrackerSetEntry) {
  if (entry.deviceId === null || entry.trackerNum === null) return undefined;
  return trackers.find(
    ({ tracker }) =>
      tracker.trackerId?.deviceId?.id === entry.deviceId &&
      tracker.trackerId?.trackerNum === entry.trackerNum
  );
}

export interface TrackerSetStatus {
  connected: number;
  total: number;
  /** Hardware status of the connected tracker with the least battery left */
  lowestBattery: { value: number; voltage: number | null } | null;
}

function getSetStatus(
  set: TrackerSet,
  connectedTrackers: FlatDeviceTracker[]
): TrackerSetStatus {
  const connected = set.trackers
    .map((entry) => findTracker(connectedTrackers, entry))
    .filter((tracker) => !!tracker);

  const lowestBattery = connected.reduce<TrackerSetStatus['lowestBattery']>(
    (lowest, { device }) => {
      const pct = device?.hardwareStatus?.batteryPctEstimate;
      if (pct === null || pct === undefined) return lowest;
      const value = pct / 100;
      if (lowest && lowest.value <= value) return lowest;
      return { value, voltage: device?.hardwareStatus?.batteryVoltage ?? null };
    },
    null
  );

  return { connected: connected.length, total: set.trackers.length, lowestBattery };
}

export const trackerSetsStatusAtom = atom((get) => {
  const connectedTrackers = get(connectedTrackersAtom);
  return new Map(
    get(trackerSetsAtom)?.sets.map((set) => [
      set.id,
      getSetStatus(set, connectedTrackers),
    ])
  );
});

/**
 * What a new set would take if it is created from the current assignments. The server
 * only takes physical trackers, headsets and controllers are never part of a set
 */
export const capturableTrackersAtom = atom((get) => {
  const sets = get(trackerSetsAtom)?.sets ?? [];
  const assigned = get(connectedTrackersAtom).filter(
    ({ tracker: { info } }) =>
      info?.editable &&
      !info.isComputed &&
      !info.isHmd &&
      info.bodyPart !== BodyPart.NONE
  );

  const moved = new Set<FlatDeviceTracker>();
  const movedFrom = sets.filter((set) => {
    const captured = set.trackers
      .map((entry) => findTracker(assigned, entry))
      .filter((tracker) => !!tracker);
    captured.forEach((tracker) => moved.add(tracker));
    return captured.length > 0;
  });

  return {
    count: assigned.length,
    movedCount: moved.size,
    movedFrom: movedFrom.map(({ name }) => name),
  };
});

export function useTrackerSets() {
  const { sendJSONPacket } = useWebsocketAPI();
  const state = useAtomValue(trackerSetsAtom);

  const send = (action: TrackerSetsAction) =>
    sendJSONPacket({ type: PACKET_TYPE, ...action });

  return {
    state,
    createSet: (name: string, capture: boolean) =>
      send({ action: 'create', name, capture }),
    activateSet: (id: string) => send({ action: 'activate', id }),
    renameSet: (id: string, name: string) => send({ action: 'rename', id, name }),
    setHiddenFromSteamVR: (id: string, hidden: boolean) =>
      send({ action: 'set_hidden_from_steamvr', id, hidden }),
    deleteSet: (id: string) => send({ action: 'delete', id }),
  };
}

/**
 * Keeps the tracker sets in sync with the server. Has to be mounted once, and only
 * while connected so that every new connection subscribes again
 */
export function useTrackerSetsSync() {
  const { sendJSONPacket, useJSONPacket, useRPCPacket } = useWebsocketAPI();
  const setState = useSetAtom(trackerSetsAtom);
  const updateState = useSetAtom(updateTrackerSetsAtom);
  const setSwappedSetId = useSetAtom(swappedSetIdAtom);

  useJSONPacket<TrackerSetsState>(PACKET_TYPE, updateState);

  useRPCPacket(RpcMessage.ResetResponse, ({ resetType, status }: ResetResponseT) => {
    if (resetType === ResetType.Full && status === ResetStatus.FINISHED)
      setSwappedSetId(null);
  });

  useEffect(() => {
    const request: JSONPacket & TrackerSetsAction = {
      type: PACKET_TYPE,
      action: 'get',
    };
    sendJSONPacket(request);
    return () => {
      // The next server we connect to may not support tracker sets
      setState(null);
      setSwappedSetId(null);
    };
  }, []);
}
