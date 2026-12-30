"""Keep the version of each bundled engine paired with its source list."""
from pathlib import Path
from datetime import datetime
root=Path(__file__).resolve().parents[1]
metadata=[]
for tag in ("easylist", "easylistspanish", "easyprivacy"):
    with (root/"filters"/(tag+".txt")).open(encoding="utf-8") as f:
        stamp=next(line.split(":",1)[1].strip() for line in f if line.startswith("! Version:"))
    datetime.strptime(stamp, "%Y%m%d%H%M")
    metadata.append(f"{tag}={stamp}\n")
(root/"app/src/main/assets/rules.properties").write_text("".join(metadata),encoding="ascii")
