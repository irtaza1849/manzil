"""Starts Manzil Studio (used by PyInstaller)."""
import sys

from manzil_studio.__main__ import cli

sys.exit(cli(sys.argv[1:]))
