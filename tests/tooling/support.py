from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
for relative in ("scripts", "scripts/metrics", "tests/load"):
    sys.path.insert(0, str(ROOT / relative))
