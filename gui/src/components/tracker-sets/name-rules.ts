import { ReactLocalization } from '@fluent/react';
import { TRACKER_SET_NAME_MAX_LENGTH } from '@/hooks/tracker-sets';

export const trackerSetNameRules = (l10n: ReactLocalization) => ({
  validate: (value: string) => {
    const name = value.trim();
    if (!name) return l10n.getString('tracker_sets-name-required');
    if (name.length > TRACKER_SET_NAME_MAX_LENGTH)
      return l10n.getString('tracker_sets-name-too_long', {
        max: TRACKER_SET_NAME_MAX_LENGTH,
      });
    return true;
  },
});
