"""Run the current Android guard policy tests using the project Gradle installation."""
from pathlib import Path
import os
import subprocess

root = Path(__file__).resolve().parent.parent
subprocess.run(
    [
        os.environ.get("GRADLE", "gradle"),
        ":app:testDebugUnitTest",
        "--tests",
        "com.pomodorotimer.app.focus.FocusGuardPolicyTest",
    ],
    cwd=root / "android",
    check=True,
)
