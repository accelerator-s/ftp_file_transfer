#!/usr/bin/env python3
"""
Linux (Ubuntu Wayland / X11) D-Bus 输入法桥接。
在 XWayland / XIM 不可用时，直接通过 Fcitx5 (org.fcitx.Fcitx5)
或 IBus (org.freedesktop.IBus) D-Bus 接口为 Swing 文本框提供中文输入法支持。

通信协议：stdin / stdout 行分隔 JSON。
"""

import json
import sys
import threading

try:
    import gi
    gi.require_version("Gio", "2.0")
    from gi.repository import Gio, GLib
except Exception as exc:
    sys.stdout.write(json.dumps({"event": "unavailable", "reason": str(exc)}, ensure_ascii=False) + "\n")
    sys.stdout.flush()
    sys.exit(0)


stdout_lock = threading.Lock()


def emit(obj):
    line = json.dumps(obj, ensure_ascii=False) + "\n"
    with stdout_lock:
        try:
            sys.stdout.write(line)
            sys.stdout.flush()
        except BrokenPipeError:
            sys.exit(0)


class Fcitx5Backend:
    name = "fcitx5"
    BUS_NAME = "org.fcitx.Fcitx5"
    PORTAL_PATH = "/org/freedesktop/portal/inputmethod"
    IM_IFACE = "org.fcitx.Fcitx.InputMethod1"
    IC_IFACE = "org.fcitx.Fcitx.InputContext1"

    def __init__(self, bus):
        self.bus = bus
        res = bus.call_sync(
            self.BUS_NAME,
            self.PORTAL_PATH,
            self.IM_IFACE,
            "CreateInputContext",
            GLib.Variant("(a(ss))", ([("program", "ftp_file_transfer")],)),
            GLib.VariantType("(oay)"),
            Gio.DBusCallFlags.NONE,
            2000,
            None,
        )
        self.ic_path = res.unpack()[0]
        self._sub_ids = []
        self._batch_in_flight = False
        self._last_commit_text = None

        # capability = 0: 让 Fcitx5 在原生悬浮候选窗中绘制 preedit 与候选词，
        # 不污染 Swing Document / UndoManager / 未保存圆点 / 实时搜索。
        self._call("SetCapability", "(t)", (0,))
        self._sub_ids.append(
            bus.signal_subscribe(
                self.BUS_NAME,
                self.IC_IFACE,
                "CommitString",
                self.ic_path,
                None,
                Gio.DBusSignalFlags.NONE,
                self._on_commit_signal,
            )
        )

    def _call(self, method, sig=None, args=None, ret=None, timeout=500):
        return self.bus.call_sync(
            self.BUS_NAME,
            self.ic_path,
            self.IC_IFACE,
            method,
            GLib.Variant(sig, args) if sig else None,
            GLib.VariantType(ret) if ret else None,
            Gio.DBusCallFlags.NONE,
            timeout,
            None,
        )

    def _on_commit_signal(self, _conn, _sender, _path, _iface, _signal, params):
        try:
            text = params.unpack()[0]
            if text:
                emit({"event": "commit", "text": text})
        except Exception:
            pass

    def focus_in(self):
        self._call("FocusIn")

    def focus_out(self):
        self._call("FocusOut")

    def reset(self):
        self._call("Reset")

    def set_cursor(self, x, y, w, h, scale=1.0):
        try:
            self._call("SetCursorRectV2", "(iiiid)", (int(x), int(y), int(max(1, w)), int(max(1, h)), float(scale)))
        except Exception:
            self._call("SetCursorRect", "(iiii)", (int(x), int(y), int(max(1, w)), int(max(1, h))))

    def process_key(self, keyval, keycode, state, release, timestamp):
        res = self._call(
            "ProcessKeyEventBatch",
            "(uuubu)",
            (int(keyval) & 0xFFFFFFFF, int(keycode) & 0xFFFFFFFF, int(state) & 0xFFFFFFFF, bool(release), int(timestamp) & 0xFFFFFFFF),
            "(a(uv)b)",
            timeout=500,
        )
        events, accepted = res.unpack()
        commits = []
        for ev_type, payload in events:
            if ev_type == 0 and isinstance(payload, str) and payload:
                commits.append(payload)
        return bool(accepted), "".join(commits)

    def destroy(self):
        for sid in self._sub_ids:
            try:
                self.bus.signal_unsubscribe(sid)
            except Exception:
                pass
        self._sub_ids.clear()
        try:
            self._call("DestroyIC")
        except Exception:
            pass


class IBusBackend:
    name = "ibus"
    BUS_NAME = "org.freedesktop.IBus"
    BUS_PATH = "/org/freedesktop/IBus"
    BUS_IFACE = "org.freedesktop.IBus"
    IC_IFACE = "org.freedesktop.IBus.InputContext"
    SVC_IFACE = "org.freedesktop.IBus.Service"
    # IBUS_CAP_FOCUS = 1 << 3
    CAP_FOCUS = 8

    def __init__(self, bus):
        self.bus = bus
        res = bus.call_sync(
            self.BUS_NAME,
            self.BUS_PATH,
            self.BUS_IFACE,
            "CreateInputContext",
            GLib.Variant("(s)", ("ftp_file_transfer",)),
            GLib.VariantType("(o)"),
            Gio.DBusCallFlags.NONE,
            2000,
            None,
        )
        self.ic_path = res.unpack()[0]
        self._sub_ids = []
        self._call("SetCapabilities", "(u)", (self.CAP_FOCUS,))
        self._sub_ids.append(
            bus.signal_subscribe(
                self.BUS_NAME,
                self.IC_IFACE,
                "CommitText",
                self.ic_path,
                None,
                Gio.DBusSignalFlags.NONE,
                self._on_commit_signal,
            )
        )

    def _call(self, method, sig=None, args=None, ret=None, timeout=500):
        return self.bus.call_sync(
            self.BUS_NAME,
            self.ic_path,
            self.IC_IFACE,
            method,
            GLib.Variant(sig, args) if sig else None,
            GLib.VariantType(ret) if ret else None,
            Gio.DBusCallFlags.NONE,
            timeout,
            None,
        )

    def _on_commit_signal(self, _conn, _sender, _path, _iface, _signal, params):
        try:
            # IBusText struct: (s, a{sv}, s, v) -> text is usually field 2
            val = params.unpack()[0]
            text = ""
            if isinstance(val, tuple) and len(val) >= 3 and isinstance(val[2], str):
                text = val[2]
            elif isinstance(val, str):
                text = val
            if text:
                emit({"event": "commit", "text": text})
        except Exception:
            pass

    def focus_in(self):
        self._call("FocusIn")

    def focus_out(self):
        self._call("FocusOut")

    def reset(self):
        self._call("Reset")

    def set_cursor(self, x, y, w, h, scale=1.0):
        self._call("SetCursorLocation", "(iiii)", (int(x), int(y), int(max(1, w)), int(max(1, h))))

    def process_key(self, keyval, keycode, state, release, timestamp):
        st = int(state) & 0xFFFFFFFF
        if release:
            st |= (1 << 30)  # IBUS_RELEASE_MASK
        res = self._call(
            "ProcessKeyEvent",
            "(uuu)",
            (int(keyval) & 0xFFFFFFFF, int(keycode) & 0xFFFFFFFF, st),
            "(b)",
            timeout=500,
        )
        accepted = bool(res.unpack()[0])
        return accepted, ""

    def destroy(self):
        for sid in self._sub_ids:
            try:
                self.bus.signal_unsubscribe(sid)
            except Exception:
                pass
        self._sub_ids.clear()
        try:
            self.bus.call_sync(
                self.BUS_NAME, self.ic_path, self.SVC_IFACE,
                "Destroy", None, None, Gio.DBusCallFlags.NONE, 500, None
            )
        except Exception:
            pass


def has_name(bus, name):
    try:
        r = bus.call_sync(
            "org.freedesktop.DBus", "/org/freedesktop/DBus",
            "org.freedesktop.DBus", "NameHasOwner",
            GLib.Variant("(s)", (name,)), GLib.VariantType("(b)"),
            Gio.DBusCallFlags.NONE, 1000, None,
        )
        return bool(r.unpack()[0])
    except Exception:
        return False


def open_backend(bus):
    # 优先连接 Fcitx5（即便它同时模拟了 org.freedesktop.IBus）
    if has_name(bus, Fcitx5Backend.BUS_NAME):
        try:
            return Fcitx5Backend(bus)
        except Exception:
            pass
    if has_name(bus, IBusBackend.BUS_NAME):
        try:
            return IBusBackend(bus)
        except Exception:
            pass
    return None


def main():
    try:
        bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
    except Exception as exc:
        emit({"event": "unavailable", "reason": str(exc)})
        return

    backend = open_backend(bus)
    if backend is None:
        emit({"event": "unavailable", "reason": "no_dbus_ime"})
        return

    loop = GLib.MainLoop()

    def handle_stdin():
        try:
            for line in sys.stdin:
                line = line.strip()
                if not line:
                    continue
                try:
                    msg = json.loads(line)
                except Exception:
                    continue
                cmd = msg.get("cmd")
                if cmd == "quit":
                    break
                try:
                    if cmd == "focus_in":
                        backend.focus_in()
                    elif cmd == "focus_out":
                        backend.focus_out()
                    elif cmd == "reset":
                        backend.reset()
                    elif cmd == "cursor":
                        backend.set_cursor(
                            msg.get("x", 0), msg.get("y", 0),
                            msg.get("w", 2), msg.get("h", 20),
                            msg.get("scale", 1.0),
                        )
                    elif cmd == "key":
                        req_id = msg.get("id", 0)
                        accepted, commit = backend.process_key(
                            msg.get("keyval", 0),
                            msg.get("keycode", 0),
                            msg.get("state", 0),
                            msg.get("release", False),
                            msg.get("time", 0),
                        )
                        emit({
                            "event": "key_result",
                            "id": req_id,
                            "accepted": accepted,
                            "commit": commit,
                        })
                except Exception as exc:
                    if cmd == "key":
                        emit({
                            "event": "key_result",
                            "id": msg.get("id", 0),
                            "accepted": False,
                            "commit": "",
                        })
                    emit({"event": "error", "message": str(exc)})
        finally:
            GLib.idle_add(loop.quit)

    reader = threading.Thread(target=handle_stdin, daemon=True)
    reader.start()

    emit({"event": "ready", "backend": backend.name})
    try:
        loop.run()
    finally:
        backend.destroy()


if __name__ == "__main__":
    main()
