#!/usr/bin/env python3
from pathlib import Path
import importlib.util

root = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('recovery_install', root / 'deploy/install-recovery-0421.py')
installer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(installer)
updated = (root / 'public/assets/app.js').read_text()
assert installer.merge_ui(updated, updated) == updated
start = updated.index(installer.START)
end = updated.index(installer.END, start)
old = updated[:start] + updated[end:]
old = old.replace("['recovery-holds','Recovery holds','enrollments'],", '')
old = old.replace("else if (hash === 'recovery-holds') await recoveryHolds(epoch);", '')
old = old.replace(",'recovery-holds':'Recovery holds'", '')
old += '\n// Preserve independently deployed UI changes.\n'
merged = installer.merge_ui(old, updated)
assert merged.endswith('// Preserve independently deployed UI changes.\n')
assert merged.count(installer.START) == 1
assert "else if (hash === 'recovery-holds') await recoveryHolds(epoch);" in merged
assert "['recovery-holds','Recovery holds','enrollments']" in merged
assert "state.user.role==='owner'" in merged and "review(r,'restore_allow')" in merged
assert installer.merge_ui(merged, updated) == merged
try:
    installer.merge_ui('unexpected UI', updated)
except ValueError:
    pass
else:
    raise AssertionError('Unknown UI must not be overwritten')
print('PASS recovery update restores missing route/navigation, preserves other UI, and is repeatable')
