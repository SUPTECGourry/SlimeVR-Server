import { useLocalization } from '@fluent/react';
import classNames from 'classnames';
import { useAtom, useAtomValue } from 'jotai';
import { useState } from 'react';
import { Button } from '@/components/commons/Button';
import { CheckIcon } from '@/components/commons/icon/CheckIcon';
import { CrossIcon } from '@/components/commons/icon/CrossIcon';
import { EyeIcon } from '@/components/commons/icon/EyeIcon';
import { GearIcon } from '@/components/commons/icon/GearIcon';
import { Typography } from '@/components/commons/Typography';
import { TrackerBattery } from '@/components/tracker/TrackerBattery';
import {
  swappedSetIdAtom,
  TrackerSet,
  TrackerSetStatus,
  trackerSetsStatusAtom,
  useTrackerSets,
} from '@/hooks/tracker-sets';
import { CreateTrackerSetModal } from './CreateTrackerSetModal';
import { ManageTrackerSetsModal } from './ManageTrackerSetsModal';

function TrackerSetButton({
  set,
  status,
  active,
  onClick,
}: {
  set: TrackerSet;
  status: TrackerSetStatus | undefined;
  active: boolean;
  onClick: () => void;
}) {
  const { l10n } = useLocalization();
  const { connected = 0, total = 0, lowestBattery = null } = status ?? {};

  return (
    <button
      type="button"
      aria-pressed={active}
      aria-label={l10n.getString('tracker_sets-set-label', {
        name: set.name,
        connected,
        total,
      })}
      onClick={onClick}
      className={classNames(
        'flex flex-col gap-1 px-3 py-2 rounded-lg border-2 text-left',
        'flex-grow min-w-0 focus:ring-4',
        active
          ? 'bg-accent-background-40 border-accent-background-20'
          : 'bg-background-60 border-transparent hover:bg-background-50'
      )}
    >
      <div className="flex w-full gap-2 items-center justify-between">
        <div className="min-w-0 break-words">
          <Typography bold truncate>
            {set.name}
          </Typography>
        </div>
        {active && (
          <div className="flex gap-1 items-center fill-background-10 flex-shrink-0">
            <CheckIcon size={10} />
            <Typography
              id="tracker_sets-set-in_use"
              whitespace="whitespace-nowrap"
            />
          </div>
        )}
      </div>
      <div className="flex w-full gap-2 items-center justify-between">
        <Typography
          id="tracker_sets-set-count"
          vars={{ connected, total }}
          color={active ? 'primary' : 'text-background-20'}
          whitespace="whitespace-nowrap"
        />
        {lowestBattery && (
          <TrackerBattery
            value={lowestBattery.value}
            voltage={lowestBattery.voltage}
          />
        )}
      </div>
    </button>
  );
}

function SteamVRToggle({
  set,
  onToggle,
}: {
  set: TrackerSet;
  onToggle: () => void;
}) {
  const { l10n } = useLocalization();
  const id = set.hiddenFromSteamVR
    ? 'tracker_sets-steamvr-show'
    : 'tracker_sets-steamvr-hide';

  return (
    <button
      type="button"
      aria-label={l10n.getString(`${id}-label`, { name: set.name })}
      onClick={onToggle}
      className="flex gap-2 items-center justify-center px-3 py-1 rounded-lg bg-background-60 hover:bg-background-50 text-background-10 focus:ring-4"
    >
      <EyeIcon width={16} closed={set.hiddenFromSteamVR} />
      <Typography id={id} whitespace="whitespace-nowrap" />
    </button>
  );
}

function HiddenHint({ set }: { set: TrackerSet | undefined }) {
  return (
    <div role="status">
      {set?.hiddenFromSteamVR && (
        <div className="bg-background-60 rounded-md px-3 py-2">
          <Typography
            id="tracker_sets-steamvr-hidden"
            vars={{ name: set.name }}
          />
        </div>
      )}
    </div>
  );
}

function SwappedHint({ sets }: { sets: TrackerSet[] }) {
  const { l10n } = useLocalization();
  const [swappedSetId, setSwappedSetId] = useAtom(swappedSetIdAtom);
  const swappedSet = sets.find(({ id }) => id === swappedSetId);

  return (
    <div role="status">
      {swappedSet && (
        <div className="flex gap-2 items-center justify-between bg-accent-background-50 rounded-md px-3 py-2">
          <Typography
            id="tracker_sets-swapped"
            vars={{ name: swappedSet.name }}
            color="text-accent-background-10"
          />
          <button
            type="button"
            className="fill-accent-background-10 flex-shrink-0 p-1 rounded-md focus:ring-4"
            aria-label={l10n.getString('tracker_sets-swapped-dismiss')}
            onClick={() => setSwappedSetId(null)}
          >
            <CrossIcon size={16} />
          </button>
        </div>
      )}
    </div>
  );
}

export function TrackerSetSwitcher({ className }: { className?: string }) {
  const { l10n } = useLocalization();
  const { state, activateSet, setHiddenFromSteamVR } = useTrackerSets();
  const statuses = useAtomValue(trackerSetsStatusAtom);
  const [createOpen, setCreateOpen] = useState(false);
  const [manageOpen, setManageOpen] = useState(false);

  // The server didn't answer (yet), it may not support tracker sets
  if (!state) return null;

  const hasSets = state.sets.length > 0;
  const manageLabel = l10n.getString('tracker_sets-manage');

  return (
    <section
      className={classNames('flex flex-col gap-2', className)}
      aria-label={l10n.getString('tracker_sets-title')}
    >
      <CreateTrackerSetModal
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
      />
      <ManageTrackerSetsModal
        isOpen={manageOpen}
        onClose={() => setManageOpen(false)}
      />
      <div className="flex flex-wrap gap-2 items-stretch">
        {!hasSets && (
          <div className="flex flex-col justify-center flex-grow basis-60">
            <Typography id="tracker_sets-intro" color="secondary" />
          </div>
        )}
        {state.sets.map((set) => (
          <div
            key={set.id}
            className="flex flex-col gap-1 flex-grow basis-44 min-w-0 max-w-xs"
          >
            <TrackerSetButton
              set={set}
              status={statuses.get(set.id)}
              active={set.id === state.activeSetId}
              onClick={() => activateSet(set.id)}
            />
            {state.steamVRSupported && (
              <SteamVRToggle
                set={set}
                onToggle={() =>
                  setHiddenFromSteamVR(set.id, !set.hiddenFromSteamVR)
                }
              />
            )}
          </div>
        ))}
        <div className="flex gap-2 items-center">
          <Button
            variant="secondary"
            id="tracker_sets-new"
            className="whitespace-nowrap"
            onClick={() => setCreateOpen(true)}
          />
          {hasSets && (
            <Button
              variant="secondary"
              rounded
              icon={<GearIcon size={18} />}
              aria-label={manageLabel}
              title={manageLabel}
              onClick={() => setManageOpen(true)}
            />
          )}
        </div>
      </div>
      {state.steamVRSupported && (
        <HiddenHint
          set={state.sets.find(({ id }) => id === state.activeSetId)}
        />
      )}
      <SwappedHint sets={state.sets} />
    </section>
  );
}
