# /// script
# requires-python = ">=3.11"
# dependencies = ["python-roborock==7.41.0"]
# ///
"""Phase 1: log in to Roborock, list devices and routines, run one you pick.

Uses python-roborock (Apache-2.0): https://github.com/python-roborock/python-roborock
Nothing is saved: the login lives in memory and is gone when the script ends.
"""

import asyncio
import getpass
import logging
import sys

import aiohttp
from roborock.exceptions import (
    RoborockException,
    RoborockInvalidCode,
    RoborockInvalidCredentials,
)
from roborock.web_api import RoborockApiClient

# python-roborock logs whole login replies, keys included, when one has an unexpected shape.
logging.disable(logging.CRITICAL)

EXPECTED_MODEL = "roborock.vacuum.a135"  # Qrevo Curv


def explain(err: Exception) -> str:
    """Name an error by type and numeric code only: server text could hold private data."""
    detail = err.args[0] if err.args else None
    code = detail.get("code") if isinstance(detail, dict) else None
    name = type(err).__name__
    return f"{name} (code {code})" if type(code) is int else name


async def log_in(session: aiohttp.ClientSession):
    email = input("Roborock account email: ").strip()
    api = RoborockApiClient(email, session=session)
    await api.request_code_v4()
    print("Code sent. Check your email (and spam).")
    for attempts_left in (2, 1, 0):
        code = getpass.getpass("One-time code (hidden while you type): ").strip()
        try:
            return api, await api.code_login_v4(code)
        except RoborockInvalidCode:
            if not attempts_left:
                raise
            print("That code was not accepted. Try again.")


async def list_routines(api, user) -> list[tuple]:
    """Print every device and its routines. Returns (routine, device) pairs."""
    home = await api.get_home_data_v3(user)
    shared = {d.duid for d in home.received_devices or []}
    devices = home.get_all_devices()
    if not devices:
        print("\nNo devices on this account. Is the vacuum in the Roborock app (not Mi Home)?")
    found = []
    for device in devices:
        product = home.product_map.get(device.product_id)
        model = product.model if product else "unknown model"
        notes = [model, f"protocol {device.pv}", "online" if device.online else "OFFLINE"]
        if device.duid in shared:
            notes.append("shared with you")
        if model == EXPECTED_MODEL:
            notes.append("Qrevo Curv")
        print(f"\n{device.name} ({', '.join(notes)})")
        try:
            routines = await api.get_scenes(user, device.duid)
        except RoborockInvalidCredentials:
            raise
        except (RoborockException, aiohttp.ClientError) as err:
            print(f"  Could not read routines: {explain(err)}")
            continue
        if not routines:
            print("  No routines found. Create one in the Roborock app first.")
        for routine in routines:
            found.append((routine, device))
            print(f"  [{len(found)}] {routine.name}  (routine ID: {routine.id})")
    return found


async def run_one(api, user, found: list[tuple]) -> int:
    choice = input("\nNumber of the routine to run (Enter to quit): ").strip()
    if not choice:
        print("Nothing was run.")
        return 0
    if not choice.isdecimal() or not 1 <= int(choice) <= len(found):
        print("Not a number from the list. Nothing was run.")
        return 1
    routine, device = found[int(choice) - 1]
    print(f'\nThis will physically start "{device.name}" with "{routine.name}".')
    if input("Type yes to run it: ").strip().lower() != "yes":
        print("Nothing was run.")
        return 0
    try:
        await api.execute_scene(user, routine.id)
    except RoborockException as err:
        if err.args and isinstance(err.args[0], dict):
            print(f"FAILED: Roborock refused the request. {explain(err)}")
        else:
            print(f"NOT CONFIRMED: check the vacuum before retrying. {explain(err)}")
        return 1
    except Exception as err:  # no clear answer, so never claim success
        print(f"NOT CONFIRMED: check the vacuum before retrying. {explain(err)}")
        return 1
    print("ACCEPTED by Roborock's cloud. Check that the vacuum actually started.")
    return 0


async def main() -> int:
    timeout = aiohttp.ClientTimeout(total=20)
    async with aiohttp.ClientSession(timeout=timeout) as session:
        try:
            api, user = await log_in(session)
            print("Logged in.")
            found = await list_routines(api, user)
        except (RoborockException, aiohttp.ClientError) as err:
            print(f"\nStopped: {explain(err)}")
            return 1
        return await run_one(api, user, found) if found else 1


if __name__ == "__main__":
    if not sys.stdin.isatty():
        sys.exit("Run this in your own terminal window, so only you type the code.")
    try:
        sys.exit(asyncio.run(main()))
    except (KeyboardInterrupt, EOFError):
        # Ctrl+C while a run request is in flight cannot recall it.
        sys.exit("\nStopped. If you had already typed yes, check the vacuum.")
