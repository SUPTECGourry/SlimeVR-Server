import { ReactLocalization, useLocalization } from '@fluent/react';
import { useAtomValue } from 'jotai';
import { useForm } from 'react-hook-form';
import { useNavigate } from 'react-router-dom';
import { BaseModal } from '@/components/commons/BaseModal';
import { Button } from '@/components/commons/Button';
import { Input } from '@/components/commons/Input';
import { Radio } from '@/components/commons/Radio';
import { Typography } from '@/components/commons/Typography';
import {
  capturableTrackersAtom,
  TrackerSet,
  useTrackerSets,
} from '@/hooks/tracker-sets';
import { useLocaleConfig } from '@/i18n/config';
import { trackerSetNameRules } from './name-rules';

interface CreateTrackerSetForm {
  name: string;
  start: 'capture' | 'empty';
}

function getDefaultName(l10n: ReactLocalization, sets: TrackerSet[]) {
  return (
    [...'ABCDEFGHIJKLMNOPQRSTUVWXYZ']
      .map((letter) =>
        l10n
          .getString('tracker_sets-default_name', { letter })
          // Fluent wraps variables in invisible isolation marks, don't save those
          .replace(/[\u2068\u2069]/g, '')
      )
      .find((name) => sets.every((set) => set.name !== name)) ?? ''
  );
}

function CreateTrackerSetContent({ onClose }: { onClose: () => void }) {
  const { l10n } = useLocalization();
  const { currentLocales } = useLocaleConfig();
  const navigate = useNavigate();
  const { state, createSet } = useTrackerSets();
  const capturable = useAtomValue(capturableTrackersAtom);

  const { control, handleSubmit, watch } = useForm<CreateTrackerSetForm>({
    defaultValues: {
      name: getDefaultName(l10n, state?.sets ?? []),
      start: capturable.count > capturable.movedCount ? 'capture' : 'empty',
    },
  });

  const nothingToCapture =
    watch('start') === 'capture' && capturable.count === 0;

  const onSubmit = ({ name, start }: CreateTrackerSetForm) => {
    createSet(name.trim(), start === 'capture');
    onClose();
    if (start === 'empty') {
      navigate('/onboarding/trackers-assign', { state: { alonePage: true } });
    }
  };

  return (
    <form className="flex flex-col gap-4" onSubmit={handleSubmit(onSubmit)}>
      <Typography variant="main-title" id="tracker_sets-create-title" />
      <Input
        control={control}
        name="name"
        variant="secondary"
        label={l10n.getString('tracker_sets-name')}
        rules={trackerSetNameRules(l10n)}
      />
      <div className="flex flex-col gap-2">
        <Radio
          control={control}
          name="start"
          value="capture"
          disabled={capturable.count === 0}
        >
          <Typography bold id="tracker_sets-create-capture" />
          <Typography
            id="tracker_sets-create-capture-description"
            vars={{ count: capturable.count }}
          />
          {capturable.movedCount > 0 && (
            <Typography
              id="tracker_sets-create-capture-moves"
              vars={{
                count: capturable.movedCount,
                sets: new Intl.ListFormat(currentLocales).format(
                  capturable.movedFrom
                ),
              }}
            />
          )}
        </Radio>
        <Radio control={control} name="start" value="empty">
          <Typography bold id="tracker_sets-create-empty" />
          <Typography id="tracker_sets-create-empty-description" />
        </Radio>
      </div>
      <div className="flex justify-between gap-2">
        <Button
          variant="tertiary"
          id="tracker_sets-cancel"
          onClick={() => onClose()}
        />
        <Button
          variant="primary"
          type="submit"
          id="tracker_sets-create-confirm"
          disabled={nothingToCapture}
        />
      </div>
    </form>
  );
}

export function CreateTrackerSetModal({
  isOpen,
  onClose,
}: {
  isOpen: boolean;
  onClose: () => void;
}) {
  return (
    <BaseModal
      important
      isOpen={isOpen}
      onRequestClose={onClose}
      appendClasses="w-full max-w-xl max-h-[90vh] overflow-y-auto"
    >
      <CreateTrackerSetContent onClose={onClose} />
    </BaseModal>
  );
}
