import { collection, deleteDoc, doc, onSnapshot, setDoc, updateDoc } from 'firebase/firestore';
import { db } from '../../firebase';

export interface Step {
  id: number;
  description: string;
}

export interface Scenario {
  id: string;
  goal: string;
  steps: Step[];
  createdAt: Date;
  updatedAt: Date;
}

export interface Draft {
  id: string;
  goal: string;
  steps: Step[];
}

const scenarios = collection(db, 'testScenarios');

const toDate = (value?: { seconds: number }) => (value ? new Date(value.seconds * 1000) : new Date());

/** Newest first. Ordered by creation, so the list holds still while a scenario is edited. */
export function watchScenarios(onChange: (list: Scenario[]) => void, onError: () => void) {
  return onSnapshot(
    scenarios,
    (snapshot) => {
      const list = snapshot.docs.map((entry) => {
        const data = entry.data();
        return {
          id: entry.id,
          goal: data.goal ?? '',
          steps: data.steps ?? [],
          createdAt: toDate(data.createdAt),
          updatedAt: toDate(data.updatedAt),
        };
      });
      onChange(list.sort((a, b) => b.createdAt.getTime() - a.createdAt.getTime()));
    },
    onError,
  );
}

/** The id exists before the first save, so quick edits can never create the scenario twice. */
export const newDraft = (): Draft => ({ id: doc(scenarios).id, goal: '', steps: [] });

export function saveDraft({ id, goal, steps }: Draft, isNew: boolean) {
  const now = new Date();
  const fields = { name: goal, goal, steps, updatedAt: now };
  const ref = doc(db, 'testScenarios', id);
  return isNew ? setDoc(ref, { ...fields, createdAt: now }) : updateDoc(ref, fields);
}

export const deleteScenario = (id: string) => deleteDoc(doc(db, 'testScenarios', id));
