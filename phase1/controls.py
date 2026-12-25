# /// script
# requires-python = ">=3.11"
# dependencies = ["python-roborock==7.41.0"]
# ///
"""Throwaway test: pause, resume and dock through Roborock's cloud (MQTT only).

Uses python-roborock (Apache-2.0): https://github.com/python-roborock/python-roborock
Nothing is saved, and no email, token or device ID is printed after login.
"""

import asyncio
import logging
import sys
import time

import aiohttp
from roborock.data.v1.v1_code_mappings import RoborockStateCode
from roborock.devices.rpc.v1_channel import RpcChannel, RpcStrategy
from roborock.devices.transport.mqtt_channel import create_mqtt_channel
from roborock.exceptions import RoborockException
from roborock.mqtt.roborock_session import create_mqtt_session
from roborock.protocol import create_mqtt_params
from roborock.protocols.v1_protocol import decode_rpc_response
from roborock.roborock_message import RoborockMessageProtocol
from roborock.util import RoborockLoggerAdapter

from routines import explain, log_in

# python-roborock logs whole login replies, keys included, when one has an unexpected shape.
logging.disable(logging.CRITICAL)

# States where a job can be waiting: off the dock, idle, paused. Seen on the real vacuum: an
# unfinished room job reports state 2 (charger_disconnected), not 10.
WAITING = (2, 3, 10)
# in_cleaning value -> (what was paused, command that resumes it). Same mapping as Home Assistant.
RESUME = {
    1: ("whole home", "app_start"),
    2: ("zones", "resume_zoned_clean"),
    3: ("rooms", "resume_segment_clean"),
}


def make_rpc(channel) -> RpcChannel:
    strategy = RpcStrategy(
        name="mqtt",
        channel=channel,
        encoder=lambda r: r.encode_message(RoborockMessageProtocol.RPC_REQUEST),
        decoder=decode_rpc_response,
    )
    return RpcChannel(lambda: [strategy], RoborockLoggerAdapter(duid="", logger=logging.getLogger("controls")))


async def read_status(rpc) -> dict:
    reply = await rpc.send_command("get_status")
    status = reply[0] if isinstance(reply, list) and reply else reply
    if not isinstance(status, dict) or "state" not in status:
        raise RoborockException("status reply had an unexpected shape")
    return status


def describe(status: dict) -> str:
    try:
        name = RoborockStateCode(status["state"]).name
    except ValueError:
        name = "unknown"
    return (
        f"{name} (state {status['state']}, in_cleaning {status.get('in_cleaning')}, "
        f"in_returning {status.get('in_returning')}, battery {status.get('battery')}%)"
    )


def resume_command(status: dict) -> tuple[str | None, str]:
    """Pick the resume command, or None if resuming could start something new."""
    state, cleaning, returning = (status.get(k) for k in ("state", "in_cleaning", "in_returning"))
    # type(), not isinstance(): True and False are not numbers here.
    if not all(type(v) is int for v in (state, cleaning, returning)) or cleaning not in (0, 1, 2, 3) or returning not in (0, 1):
        return None, "the status is incomplete or unreadable"
    if state not in WAITING or not (cleaning or returning):
        return None, "nothing is paused"
    if returning == 1:
        return "app_charge", "it was paused on its way to the dock"
    what, command = RESUME[cleaning]
    return command, f"paused job: {what}"


async def do(rpc, choice: str) -> None:
    if choice == "s":
        print(f"  Status: {describe(await read_status(rpc))}")
        return
    if choice == "r":
        command, why = resume_command(await read_status(rpc))
        if command is None:
            print(f"  NOT SENT: {why}.")
            return
        print(f"  Resuming with {command} ({why}).")
    else:
        command = {"p": "app_pause", "d": "app_charge"}[choice]
    start = time.monotonic()
    try:
        reply = await rpc.send_command(command)
    except RoborockException as err:
        print(f"  NOT CONFIRMED: {command}. Check the vacuum. {explain(err)}")
        return
    # python-roborock turns a bare "ok" into {}.
    if reply not in ("ok", ["ok"], {}):
        print(f"  NOT CONFIRMED: {command}. Check the vacuum. The reply was not ok.")
        return
    print(f"  CONFIRMED by the vacuum: {command}, {time.monotonic() - start:.1f}s")
    await asyncio.sleep(3)
    print(f"  Status 3s later: {describe(await read_status(rpc))}")


async def menu(rpc) -> None:
    while True:
        prompt = "\n[p]ause  [r]esume  [d]ock  [s]tatus  [q]uit: "
        choice = (await asyncio.to_thread(input, prompt)).strip().lower()
        if choice == "q":
            return
        if choice not in ("p", "r", "d", "s"):
            print("  Type p, r, d, s or q.")
            continue
        try:
            await do(rpc, choice)
        except RoborockException as err:
            print(f"  Could not read the status: {explain(err)}")


async def fresh_login():
    """Log in with an emailed code. Returns (user, device), or None after printing why."""
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=20)) as http:
        try:
            api, user = await log_in(http)
            home = await api.get_home_data_v3(user)
        except (RoborockException, aiohttp.ClientError) as err:
            print(f"\nStopped: {explain(err)}")
            return None
    devices = [d for d in home.get_all_devices() if d.pv == "1.0"]
    if len(devices) != 1:
        print(f"Expected exactly one protocol 1.0 vacuum, found {len(devices)}. Stopped.")
        return None
    return user, devices[0]


async def main() -> int:
    login = await fresh_login()
    if login is None:
        return 1
    user, device = login
    params = create_mqtt_params(user.rriot)
    print(f"Logged in. Connecting to {device.name} (encrypted connection: {params.tls})...")
    start = time.monotonic()
    try:
        mqtt = await create_mqtt_session(params)
    except RoborockException as err:
        print(f"Could not connect: {explain(err)}")
        return 1
    print(f"Connected in {time.monotonic() - start:.1f}s.")
    try:
        rpc = make_rpc(create_mqtt_channel(user, params, mqtt, device))
        await menu(rpc)
    except RoborockException as err:
        print(f"Could not read the status: {explain(err)}")
        return 1
    finally:
        await mqtt.close()
    return 0


if __name__ == "__main__":
    if len(sys.argv) > 1:
        sys.exit("controls.py takes no arguments. Nothing was sent.")
    if not sys.stdin.isatty():
        sys.exit("Run this in your own terminal window, so only you type the code.")
    try:
        sys.exit(asyncio.run(main()))
    except (KeyboardInterrupt, EOFError):
        sys.exit("\nStopped. Check the vacuum if you had just sent a command.")
