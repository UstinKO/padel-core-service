import { useEffect, useState } from 'react';
import { loadNamePolicy } from './playerNames';

export function usePlayerNames() {
  const [enabled, setEnabled] = useState(false);
  useEffect(() => {
    let active = true;
    void loadNamePolicy().then(value => { if (active) setEnabled(value); });
    return () => { active = false; };
  }, []);
  return enabled;
}
