"""SYNTHETIC demo: fake roads and shelters in separate files (data/demo/). Not real places.
Usage: RESQ_DEMO_PASSWORD=... python demo.py   (then start with the settings it prints)"""
import os
from pathlib import Path

from app.core.config import Settings
from app.db.init_db import init_db
from app.db.session import build_engine, build_session_factory
from app.manage import create_admin
from app.models import ResourceType, Shelter, ShelterResource, User
from app.core.security import hasher
from tests import routing_fixtures as roads

LON, LAT = 80.6, 16.5
folder = Path(__file__).parent.resolve() / "data" / "demo"
roads.NODES.update({n: (x + LON, y + LAT) for n, (x, y) in list(roads.NODES.items())})
roads.save_test_graph(folder / "roads.graphml")
url = f"sqlite:///{(folder / 'demo.db').as_posix()}"
password = os.environ.get("RESQ_DEMO_PASSWORD", "")
if len(password) < 8:
    raise SystemExit("Set RESQ_DEMO_PASSWORD (8+ characters)")
engine = build_engine(url)
init_db(engine)
with build_session_factory(engine)() as db:
    create_admin(db, "admin@example.com", password)
    if not db.query(User).filter_by(email="citizen@example.com").first():
        db.add(User(full_name="Demo Citizen", email="citizen@example.com",
                    password_hash=hasher.hash(password)))
        db.commit()
    admin = db.query(User).filter_by(email="admin@example.com").one()
    for key, node in (("A", 3), ("B", 5)):
        if db.get(Shelter, f"demo-{key}") is None:
            lon, lat = roads.NODES[node]
            db.add(Shelter(id=f"demo-{key}", name=f"[DEMO] Shelter {key}", address="Synthetic",
                           latitude=lat, longitude=lon, is_open=True, is_demo=True,
                           inventory=[ShelterResource(type=t, available=10, total=20, updated_by=admin.id)
                                      for t in ResourceType]))
    db.commit()
print(f"export RESQ_DATABASE_URL={url}\nexport RESQ_GRAPH_PATH={folder / 'roads.graphml'}")
print(f"Phone/emulator mock location: {LAT}, {LON}. Hazard pin: {LAT}, {LON + 0.0005}")
