"""Local management commands: python -m app.manage --help"""
import argparse
import getpass
import os
import sys

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.security import hasher
from app.db.init_db import init_db
from app.db.session import build_engine, build_session_factory
from app.models import ResourceType, Role, Shelter, ShelterManager, ShelterResource, User
from app.schemas import Register


def create_admin(db: Session, email: str, password: str) -> None:
    """Create the account, or promote it and reset its password."""
    data = Register(full_name="Local Administrator", email=email, password=password)
    user = db.scalar(select(User).where(User.email == data.email))
    if user is None:
        user = User(full_name=data.full_name, email=data.email)
        db.add(user)
    user.password_hash = hasher.hash(data.password)
    user.role, user.is_active = Role.ADMIN, True
    db.commit()


def assign_manager(db: Session, email: str, shelter_id: str) -> None:
    user = db.scalar(select(User).where(User.email == email.strip().lower()))
    if user is None or db.get(Shelter, shelter_id) is None:
        raise ValueError("Unknown user email or shelter id")
    if user.role != Role.ADMIN:
        user.role = Role.SHELTER_MANAGER
    if db.get(ShelterManager, (shelter_id, user.id)) is None:
        db.add(ShelterManager(shelter_id=shelter_id, user_id=user.id))
    db.commit()


def seed_demo(db: Session) -> list[Shelter]:
    """Add two synthetic shelters once. Requires an administrator."""
    admin = db.scalar(select(User).where(User.role == Role.ADMIN))
    if admin is None:
        raise ValueError("Run create-admin first")
    shelters = []
    for number, is_open in ((1, True), (2, False)):
        shelter_id = f"demo-shelter-{number}"
        shelter = db.get(Shelter, shelter_id)
        if shelter is None:
            shelter = Shelter(
                id=shelter_id, name=f"[DEMO] Test Shelter {number}",
                description="Synthetic test data. Not a real emergency facility.",
                address="Demo address (does not exist)", latitude=0, longitude=0,
                is_open=is_open, is_demo=True)
            if number == 1:
                shelter.inventory = [
                    ShelterResource(type=kind, available=10, total=20, updated_by=admin.id)
                    for kind in ResourceType]
            db.add(shelter)
        shelters.append(shelter)
    db.commit()
    return shelters


def main() -> None:
    parser = argparse.ArgumentParser(prog="python -m app.manage")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("create-admin").add_argument("--email", required=True)
    commands.add_parser("seed-demo")
    assign = commands.add_parser("assign-manager")
    assign.add_argument("--email", required=True)
    assign.add_argument("--shelter-id", required=True)
    args = parser.parse_args()

    settings = Settings()
    engine = build_engine(settings.database_url)
    init_db(engine)
    try:
        with build_session_factory(engine)() as db:
            if args.command == "create-admin":
                password = os.getenv("RESQ_ADMIN_PASSWORD") or getpass.getpass("Password: ")
                create_admin(db, args.email, password)
            elif args.command == "assign-manager":
                assign_manager(db, args.email, args.shelter_id)
            elif not settings.debug:
                raise ValueError("seed-demo requires RESQ_DEBUG=true")
            else:
                print("Demo shelter ids:", ", ".join(s.id for s in seed_demo(db)))
    except ValueError as error:
        # Pydantic errors would echo the password, so report only the messages.
        errors = getattr(error, "errors", None)
        sys.exit("Error: " + ("; ".join(e["msg"] for e in errors()) if errors else str(error)))
    print("Done")


if __name__ == "__main__":
    main()
