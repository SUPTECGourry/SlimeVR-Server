import { useLocalization } from '@fluent/react';
import { useForm } from 'react-hook-form';
import { BaseModal } from '@/components/commons/BaseModal';
import { Button } from '@/components/commons/Button';
import { ButtonConfirmModal } from '@/components/commons/ButtonConfirmModal';
import { Input } from '@/components/commons/Input';
import { Typography } from '@/components/commons/Typography';
import { TrackerSet, useTrackerSets } from '@/hooks/tracker-sets';
import { trackerSetNameRules } from './name-rules';

function TrackerSetRow({
  set,
  active,
  onDelete,
}: {
  set: TrackerSet;
  active: boolean;
  onDelete: () => void;
}) {
  const { l10n } = useLocalization();
  const { renameSet } = useTrackerSets();
  const { control, handleSubmit, watch } = useForm<{ name: string }>({
    defaultValues: { name: set.name },
  });

  return (
    <form
      className="flex flex-wrap gap-2 items-end"
      onSubmit={handleSubmit(({ name }) => renameSet(set.id, name.trim()))}
    >
      <div className="flex-grow basis-48">
        <Input
          control={control}
          name="name"
          variant="secondary"
          label={l10n.getString('tracker_sets-name')}
          rules={trackerSetNameRules(l10n)}
        />
      </div>
      <Button
        variant="tertiary"
        type="submit"
        id="tracker_sets-manage-rename"
        disabled={watch('name').trim() === set.name}
      />
      <ButtonConfirmModal
        variant="tertiary"
        id="tracker_sets-manage-delete"
        confirmLabel="tracker_sets-manage-delete-confirm"
        cancelLabel="tracker_sets-cancel"
        onConfirm={onDelete}
        onCancel={() => {}}
      >
        <Typography
          variant="main-title"
          id="tracker_sets-manage-delete-title"
          vars={{ name: set.name }}
        />
        <Typography
          id={
            active
              ? 'tracker_sets-manage-delete-active'
              : 'tracker_sets-manage-delete-inactive'
          }
        />
      </ButtonConfirmModal>
    </form>
  );
}

export function ManageTrackerSetsModal({
  isOpen,
  onClose,
}: {
  isOpen: boolean;
  onClose: () => void;
}) {
  const { state, deleteSet } = useTrackerSets();

  const onDelete = (id: string) => {
    // Nothing left to manage once the last set is deleted
    if (state?.sets.length === 1) onClose();
    deleteSet(id);
  };

  return (
    <BaseModal
      isOpen={isOpen}
      onRequestClose={onClose}
      appendClasses="w-full max-w-xl max-h-[90vh] overflow-y-auto"
    >
      <div className="flex flex-col gap-7">
        <Typography variant="main-title" id="tracker_sets-manage-title" />
        {state?.sets.map((set) => (
          <TrackerSetRow
            key={set.id}
            set={set}
            active={set.id === state.activeSetId}
            onDelete={() => onDelete(set.id)}
          />
        ))}
        <div className="flex justify-end">
          <Button
            variant="secondary"
            id="tracker_sets-close"
            onClick={onClose}
          />
        </div>
      </div>
    </BaseModal>
  );
}
