#!/usr/bin/env python3
"""Minimal StatusNotifierItem + com.canonical.dbusmenu tray helper for Linux/GNOME.

Communicates with the parent Java process over stdin/stdout JSON lines.
Exits automatically on EOF/HUP so no background process is ever orphaned.
"""

import base64
import json
import os
import sys

import dbus
import dbus.service
from dbus.mainloop.glib import DBusGMainLoop
from gi.repository import GLib

SNI_IFACE = "org.kde.StatusNotifierItem"
MENU_IFACE = "com.canonical.dbusmenu"
WATCHER_NAME = "org.kde.StatusNotifierWatcher"
WATCHER_PATH = "/StatusNotifierWatcher"
NOTIF_NAME = "org.freedesktop.Notifications"
NOTIF_PATH = "/org/freedesktop/Notifications"


def emit_event(payload):
    try:
        sys.stdout.write(json.dumps(payload, ensure_ascii=False) + "\n")
        sys.stdout.flush()
    except BrokenPipeError:
        sys.exit(0)


def build_item_props(entry):
    props = dbus.Dictionary({}, signature="sv")
    if entry.get("separator"):
        props["type"] = dbus.String("separator")
        props["visible"] = dbus.Boolean(True)
        return props
    props["label"] = dbus.String(entry.get("text", ""))
    props["enabled"] = dbus.Boolean(bool(entry.get("enabled", True)))
    props["visible"] = dbus.Boolean(True)
    icon_b64 = entry.get("icon_png")
    if icon_b64:
        try:
            raw = base64.b64decode(icon_b64)
            props["icon-data"] = dbus.ByteArray(raw)
        except Exception:
            pass
    return props


class DBusMenuObject(dbus.service.Object):
    def __init__(self, bus, icon_dir):
        super().__init__(bus, "/MenuBar")
        self.icon_dir = icon_dir
        self.revision = 1
        self.entries = []
        self.items_by_id = {}

    def set_entries(self, entries, emit_signal=True):
        self.entries = entries or []
        self.items_by_id = {}
        for entry in self.entries:
            self.items_by_id[int(entry["id"])] = entry
        self.revision += 1
        if emit_signal:
            self.LayoutUpdated(dbus.UInt32(self.revision), dbus.Int32(0))

    @dbus.service.signal(MENU_IFACE, signature="ui")
    def LayoutUpdated(self, revision, parent):
        pass

    @dbus.service.signal(MENU_IFACE, signature="a(ia{sv})a(ias)")
    def ItemsPropertiesUpdated(self, updated_props, removed_props):
        pass

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature="ss", out_signature="v")
    def Get(self, iface, prop):
        return self.GetAll(iface)[prop]

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature="s", out_signature="a{sv}")
    def GetAll(self, iface):
        if iface == MENU_IFACE:
            return dbus.Dictionary({
                "Version": dbus.UInt32(3),
                "TextDirection": dbus.String("ltr"),
                "Status": dbus.String("normal"),
                "IconThemePath": dbus.Array([self.icon_dir], signature="s"),
            }, signature="sv")
        return dbus.Dictionary({}, signature="sv")

    @dbus.service.method(MENU_IFACE, in_signature="iias", out_signature="u(ia{sv}av)")
    def GetLayout(self, parent_id, recursion_depth, property_names):
        if int(parent_id) != 0:
            empty_props = dbus.Dictionary({}, signature="sv")
            empty_children = dbus.Array([], signature="v")
            return dbus.UInt32(self.revision), dbus.Struct(
                (dbus.Int32(parent_id), empty_props, empty_children), signature="ia{sv}av"
            )
        children = []
        for entry in self.entries:
            item_id = dbus.Int32(int(entry["id"]))
            item_props = build_item_props(entry)
            child = dbus.Struct(
                (item_id, item_props, dbus.Array([], signature="v")),
                signature="ia{sv}av",
            )
            children.append(child)
        root_props = dbus.Dictionary({"children-display": dbus.String("submenu")}, signature="sv")
        root = dbus.Struct(
            (dbus.Int32(0), root_props, dbus.Array(children, signature="v")),
            signature="ia{sv}av",
        )
        return dbus.UInt32(self.revision), root

    @dbus.service.method(MENU_IFACE, in_signature="aias", out_signature="a(ia{sv})")
    def GetGroupProperties(self, ids, property_names):
        out = []
        for item_id in ids:
            entry = self.items_by_id.get(int(item_id))
            if entry is not None:
                out.append(dbus.Struct(
                    (dbus.Int32(item_id), build_item_props(entry)),
                    signature="ia{sv}",
                ))
        return dbus.Array(out, signature="(ia{sv})")

    @dbus.service.method(MENU_IFACE, in_signature="is", out_signature="v")
    def GetProperty(self, item_id, name):
        entry = self.items_by_id.get(int(item_id))
        if entry is None:
            return dbus.String("")
        props = build_item_props(entry)
        return props.get(str(name), dbus.String(""))

    @dbus.service.method(MENU_IFACE, in_signature="isvu")
    def Event(self, item_id, event_id, data, timestamp):
        ev = str(event_id)
        if ev == "clicked":
            emit_event({"ev": "click", "id": int(item_id)})
        elif ev == "opened":
            emit_event({"ev": "about"})

    @dbus.service.method(MENU_IFACE, in_signature="i", out_signature="b")
    def AboutToShow(self, item_id):
        emit_event({"ev": "about"})
        return dbus.Boolean(False)


class StatusNotifierItem(dbus.service.Object):
    def __init__(self, bus, item_id, icon_dir, icon_name, title, body):
        super().__init__(bus, "/StatusNotifierItem")
        self.item_id = item_id
        self.icon_dir = icon_dir
        self.icon_name = icon_name
        self.title = title
        self.body = body

    def update_icon(self, icon_name, emit_signal=True):
        if icon_name and icon_name != self.icon_name:
            self.icon_name = icon_name
            if emit_signal:
                self.NewIcon()

    def update_tooltip(self, title, body):
        if title != self.title or body != self.body:
            self.title = title
            self.body = body
            self.NewTitle()
            self.NewToolTip()

    @dbus.service.signal(SNI_IFACE)
    def NewTitle(self):
        pass

    @dbus.service.signal(SNI_IFACE)
    def NewIcon(self):
        pass

    @dbus.service.signal(SNI_IFACE)
    def NewToolTip(self):
        pass

    @dbus.service.signal(SNI_IFACE, signature="s")
    def NewStatus(self, status):
        pass

    @dbus.service.method(SNI_IFACE, in_signature="ii")
    def Activate(self, x, y):
        emit_event({"ev": "activate"})

    @dbus.service.method(SNI_IFACE, in_signature="ii")
    def SecondaryActivate(self, x, y):
        emit_event({"ev": "activate"})

    @dbus.service.method(SNI_IFACE, in_signature="ii")
    def ContextMenu(self, x, y):
        emit_event({"ev": "about"})

    @dbus.service.method(SNI_IFACE, in_signature="is")
    def Scroll(self, delta, orientation):
        pass

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature="ss", out_signature="v")
    def Get(self, iface, prop):
        props = self.GetAll(iface)
        if prop not in props:
            raise dbus.exceptions.DBusException(
                f"No such property '{prop}' on interface '{iface}'",
                name="org.freedesktop.DBus.Error.UnknownProperty",
            )
        return props[prop]

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature="s", out_signature="a{sv}")
    def GetAll(self, iface):
        if iface != SNI_IFACE:
            return dbus.Dictionary({}, signature="sv")
        return dbus.Dictionary({
            "Category": dbus.String("ApplicationStatus"),
            "Id": dbus.String(self.item_id),
            "Title": dbus.String(self.title),
            "Status": dbus.String("Active"),
            "WindowId": dbus.Int32(0),
            "IconThemePath": dbus.String(self.icon_dir),
            "IconName": dbus.String(self.icon_name),
            "IconAccessibleDesc": dbus.String(""),
            "OverlayIconName": dbus.String(""),
            "OverlayIconAccessibleDesc": dbus.String(""),
            "AttentionIconName": dbus.String(""),
            "AttentionAccessibleDesc": dbus.String(""),
            "AttentionIconAccessibleDesc": dbus.String(""),
            "AttentionMovieName": dbus.String(""),
            "ToolTip": dbus.Struct(
                (
                    dbus.String(self.icon_name),
                    dbus.Array([], signature="(iiay)"),
                    dbus.String(self.title),
                    dbus.String(self.body),
                ),
                signature="(sa(iiay)ss)",
            ),
            "ItemIsMenu": dbus.Boolean(False),
            "Menu": dbus.ObjectPath("/MenuBar"),
        }, signature="sv")

    @dbus.service.method(dbus.PROPERTIES_IFACE, in_signature="ssv")
    def Set(self, iface, prop, val):
        pass


def send_notification(bus, app_name, icon_path, summary, body):
    try:
        proxy = bus.get_object(NOTIF_NAME, NOTIF_PATH)
        iface = dbus.Interface(proxy, NOTIF_NAME)
        iface.Notify(
            app_name,
            dbus.UInt32(0),
            icon_path,
            summary,
            body,
            dbus.Array([], signature="s"),
            dbus.Dictionary({}, signature="sv"),
            dbus.Int32(4000),
        )
    except Exception:
        pass


def main():
    if len(sys.argv) < 5:
        sys.stderr.write("Usage: sni_tray.py <id> <icon_dir> <icon_name> <title> [init_menu_json]\n")
        return 2

    item_id, icon_dir, icon_name, title = sys.argv[1:5]
    init_menu_path = sys.argv[5] if len(sys.argv) >= 6 else None
    DBusGMainLoop(set_as_default=True)
    bus = dbus.SessionBus()

    watcher_proxy = bus.get_object(WATCHER_NAME, WATCHER_PATH)
    watcher = dbus.Interface(watcher_proxy, WATCHER_NAME)

    bus_name_str = f"org.kde.StatusNotifierItem-{os.getpid()}-1"
    bus_name = dbus.service.BusName(bus_name_str, bus)  # keep reference alive
    _ = bus_name

    sni = StatusNotifierItem(bus, item_id, icon_dir, icon_name, title, "")
    menu = DBusMenuObject(bus, icon_dir)
    # 必须在 RegisterStatusNotifierItem 之前预加载菜单项，否则 GNOME Shell 首次 GetLayout 得到空菜单后会忽略后续 LayoutUpdated，导致右键彻底失效。
    if init_menu_path and os.path.isfile(init_menu_path):
        try:
            with open(init_menu_path, "r", encoding="utf-8") as f:
                init_data = json.load(f)
            if isinstance(init_data, dict):
                if init_data.get("body"):
                    sni.body = str(init_data["body"])
                menu.set_entries(init_data.get("items", []), emit_signal=False)
        except Exception:
            pass
        finally:
            try:
                os.remove(init_menu_path)
            except OSError:
                pass
    watcher.RegisterStatusNotifierItem(bus_name_str)

    loop = GLib.MainLoop()
    buffer = [""]

    def on_stdin(fd, condition):
        if condition & GLib.IO_IN:
            chunk = os.read(fd, 65536)
            if not chunk:
                loop.quit()
                return False
            buffer[0] += chunk.decode("utf-8", errors="replace")
            icon_before = sni.icon_name
            while "\n" in buffer[0]:
                line, buffer[0] = buffer[0].split("\n", 1)
                line = line.strip()
                if not line:
                    continue
                try:
                    msg = json.loads(line)
                except Exception:
                    continue
                cmd = msg.get("cmd")
                if cmd == "icon":
                    sni.update_icon(msg.get("name", ""), emit_signal=False)
                elif cmd == "tooltip":
                    sni.update_tooltip(msg.get("title", ""), msg.get("body", ""))
                elif cmd == "menu":
                    menu.set_entries(msg.get("items", []))
                elif cmd == "notify":
                    icon_file = os.path.join(icon_dir, f"{sni.icon_name}.svg")
                    send_notification(bus, title, icon_file, msg.get("title", ""), msg.get("body", ""))
                elif cmd == "quit":
                    loop.quit()
                    return False
            if sni.icon_name != icon_before:
                sni.NewIcon()
        if condition & (GLib.IO_HUP | GLib.IO_ERR):
            loop.quit()
            return False
        return True

    GLib.io_add_watch(sys.stdin.fileno(), GLib.IO_IN | GLib.IO_HUP | GLib.IO_ERR, on_stdin)
    emit_event({"ev": "ready"})
    loop.run()
    return 0


if __name__ == "__main__":
    sys.exit(main())
