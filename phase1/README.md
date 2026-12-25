# Test scripts

Small Python scripts that check Roborock's cloud without the app. They came before the app and are kept for finding out whether a failure is ours or Roborock's. Run them with [uv](https://docs.astral.sh/uv/), in your own terminal.

**`routines.py` and `controls.py` can move a real vacuum.** Make sure that is fine first.

| Script | What it does |
|---|---|
| `routines.py` | Logs in, lists devices and routines, runs one you pick after you type `yes` |
| `controls.py` | Pauses, resumes and docks over MQTT |

Both ask for a login code each time and save nothing.
