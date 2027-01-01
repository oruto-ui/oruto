package org.glavo.oruto.platform.xdg.internal.wayland;

import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// LP64 wl_interface and wl_message tables owned by the display arena.
@NotNullByDefault
public final class WaylandProtocolDefs {
    /// Addresses are assigned before resolving cyclic protocol references.
    private final Map<String, MemorySegment> interfaces = new LinkedHashMap<>();
    /// Request and event lists awaiting relocation.
    private final Map<String, @Unmodifiable List<String>> messages = new HashMap<>();
    /// Display lifetime.
    private final Arena arena;

    /// Each entry is name:wire-signature followed by object/new-id argument types in order.
    public WaylandProtocolDefs(Arena arena) {
        this.arena = arena;
        define("wl_display", 1,
                "sync:n:wl_callback get_registry:n:wl_registry",
                "error:ous:- delete_id:u");
        define("wl_registry", 1,
                "bind:usun:-",
                "global:usu global_remove:u");
        define("wl_callback", 1,
                "",
                "done:u");
        define("wl_compositor", 7,
                "create_surface:n:wl_surface create_region:n:wl_region release:7",
                "");
        define("wl_shm_pool", 3,
                "create_buffer:niiiiu:wl_buffer destroy: resize:i",
                "");
        define("wl_shm", 3,
                "create_pool:nhi:wl_shm_pool release:2",
                "format:u");
        define("wl_buffer", 1,
                "destroy:",
                "release:");
        define("wl_data_offer", 4,
                "accept:u?s receive:sh destroy: finish:3 set_actions:3uu",
                "offer:s source_actions:3u action:3u");
        define("wl_data_source", 4,
                "offer:s destroy: set_actions:3u",
                "target:?s send:sh cancelled: dnd_drop_performed:3 dnd_finished:3 action:3u");
        define("wl_data_device", 4,
                "start_drag:?oo?ou:wl_data_source:wl_surface:wl_surface set_selection:?ou:wl_data_source release:2",
                "data_offer:n:wl_data_offer enter:uoff?o:wl_surface:wl_data_offer leave: motion:uff drop: selection:?o:wl_data_offer");
        define("wl_data_device_manager", 4,
                "create_data_source:n:wl_data_source get_data_device:no:wl_data_device:wl_seat release:4",
                "");
        define("zwp_primary_selection_offer_v1", 1,
                "receive:sh destroy:",
                "offer:s");
        define("zwp_primary_selection_source_v1", 1,
                "offer:s destroy:",
                "send:sh cancelled:");
        define("zwp_primary_selection_device_v1", 1,
                "set_selection:?ou:zwp_primary_selection_source_v1 destroy:",
                "data_offer:n:zwp_primary_selection_offer_v1 selection:?o:zwp_primary_selection_offer_v1");
        define("zwp_primary_selection_device_manager_v1", 1,
                "create_source:n:zwp_primary_selection_source_v1 get_device:no:zwp_primary_selection_device_v1:wl_seat destroy:",
                "");
        define("wl_surface", 7,
                "destroy: attach:?oii:wl_buffer damage:iiii frame:n:wl_callback set_opaque_region:?o:wl_region set_input_region:?o:wl_region commit: set_buffer_transform:2i set_buffer_scale:3i damage_buffer:4iiii offset:5ii get_release:7n:wl_callback",
                "enter:o:wl_output leave:o:wl_output preferred_buffer_scale:6i preferred_buffer_transform:6u");
        define("wl_seat", 11,
                "get_pointer:n:wl_pointer get_keyboard:n:wl_keyboard get_touch:n:wl_touch release:5",
                "capabilities:u name:2s");
        define("wl_pointer", 11,
                "set_cursor:u?oii:wl_surface release:3",
                "enter:uoff:wl_surface leave:uo:wl_surface motion:uff button:uuuu axis:uuf frame:5 axis_source:5u axis_stop:5uu axis_discrete:5ui axis_value120:8ui axis_relative_direction:9uu warp:11ff");
        define("wl_keyboard", 11,
                "release:3",
                "keymap:uhu enter:uoa:wl_surface leave:uo:wl_surface key:uuuu modifiers:uuuuu repeat_info:4ii");
        define("wl_touch", 11,
                "release:3",
                "down:uuoiff:wl_surface up:uui motion:uiff frame: cancel: shape:6iff orientation:6if");
        define("wl_output", 4,
                "release:3",
                "geometry:iiiiissi mode:uiii done:2 scale:2i name:4s description:4s");
        define("wl_region", 7,
                "destroy: add:iiii subtract:iiii",
                "");
        define("wl_subcompositor", 1,
                "destroy: get_subsurface:noo:wl_subsurface:wl_surface:wl_surface",
                "");
        define("wl_subsurface", 1,
                "destroy: set_position:ii place_above:o:wl_surface place_below:o:wl_surface set_sync: set_desync:",
                "");
        define("wl_fixes", 2,
                "destroy: destroy_registry:o:wl_registry ack_global_remove:2ou:wl_registry",
                "");
        define("xdg_wm_base", 7,
                "destroy: create_positioner:n:xdg_positioner get_xdg_surface:no:xdg_surface:wl_surface pong:u",
                "ping:u");
        define("xdg_positioner", 7,
                "destroy: set_size:ii set_anchor_rect:iiii set_anchor:u set_gravity:u set_constraint_adjustment:u set_offset:ii set_reactive:3 set_parent_size:3ii set_parent_configure:3u",
                "");
        define("xdg_surface", 7,
                "destroy: get_toplevel:n:xdg_toplevel get_popup:n?oo:xdg_popup:xdg_surface:xdg_positioner set_window_geometry:iiii ack_configure:u",
                "configure:u");
        define("xdg_toplevel", 7,
                "destroy: set_parent:?o:xdg_toplevel set_title:s set_app_id:s show_window_menu:ouii:wl_seat move:ou:wl_seat resize:ouu:wl_seat set_max_size:ii set_min_size:ii set_maximized: unset_maximized: set_fullscreen:?o:wl_output unset_fullscreen: set_minimized:",
                "configure:iia close: configure_bounds:4ii wm_capabilities:5a");
        define("xdg_popup", 7,
                "destroy: grab:ou:wl_seat reposition:3ou:xdg_positioner",
                "configure:iiii popup_done: repositioned:3u");
        define("xdg_wm_dialog_v1", 1,
                "destroy: get_xdg_dialog:no:xdg_dialog_v1:xdg_toplevel",
                "");
        define("xdg_dialog_v1", 1,
                "destroy: set_modal: unset_modal:",
                "");
        define("wp_fractional_scale_manager_v1", 1,
                "destroy: get_fractional_scale:no:wp_fractional_scale_v1:wl_surface",
                "");
        define("wp_fractional_scale_v1", 1,
                "destroy:",
                "preferred_scale:u");
        define("zwp_text_input_manager_v3", 1,
                "destroy: get_text_input:no:zwp_text_input_v3:wl_seat", "");
        define("zwp_text_input_v3", 1,
                "destroy: enable: disable: set_surrounding_text:sii set_text_change_cause:u "
                        + "set_content_type:uu set_cursor_rectangle:iiii commit:",
                "enter:o:wl_surface leave:o:wl_surface preedit_string:?sii commit_string:?s "
                        + "delete_surrounding_text:uu done:u");
        define("ext_background_effect_manager_v1", 1,
                "destroy: get_background_effect:no:ext_background_effect_surface_v1:wl_surface",
                "capabilities:u");
        define("ext_background_effect_surface_v1", 1, "destroy: set_blur_region:?o:wl_region", "");
        define("wp_viewporter", 1,
                "destroy: get_viewport:no:wp_viewport:wl_surface",
                "");
        define("wp_viewport", 1,
                "destroy: set_source:ffff set_destination:ii",
                "");
        define("zwp_linux_dmabuf_v1", 4,
                "destroy: create_params:n:zwp_linux_buffer_params_v1 get_default_feedback:4n:zwp_linux_dmabuf_feedback_v1 get_surface_feedback:4no:zwp_linux_dmabuf_feedback_v1:wl_surface",
                "format:u modifier:3uuu");
        define("zwp_linux_buffer_params_v1", 4,
                "destroy: add:hiiuuu create:iiuu create_immed:2niiuu:wl_buffer",
                "created:n:wl_buffer failed:");
        define("zwp_linux_dmabuf_feedback_v1", 4,
                "destroy:",
                "done: format_table:hu main_device:a tranche_done: tranche_target_device:a tranche_formats:a tranche_flags:u");
        define("xdg_activation_v1", 1,
                "destroy: get_activation_token:n:xdg_activation_token_v1 activate:so:wl_surface", "");
        define("xdg_activation_token_v1", 1,
                "set_serial:uo:wl_seat set_app_id:s set_surface:o:wl_surface commit: destroy:", "done:s");
        define("zwp_relative_pointer_manager_v1", 1,
                "destroy: get_relative_pointer:no:zwp_relative_pointer_v1:wl_pointer", "");
        define("zwp_relative_pointer_v1", 1, "destroy:", "relative_motion:uuffff");
        define("zwp_pointer_constraints_v1", 1,
                "destroy: lock_pointer:noo?ou:zwp_locked_pointer_v1:wl_surface:wl_pointer:wl_region"
                        + " confine_pointer:noo?ou:zwp_confined_pointer_v1:wl_surface:wl_pointer:wl_region", "");
        define("zwp_locked_pointer_v1", 1, "destroy: set_cursor_position_hint:ff set_region:?o:wl_region",
                "locked: unlocked:");
        define("zwp_confined_pointer_v1", 1, "destroy: set_region:?o:wl_region", "confined: unconfined:");
        define("zwp_idle_inhibit_manager_v1", 1, "destroy: create_inhibitor:no:zwp_idle_inhibitor_v1:wl_surface", "");
        define("zwp_idle_inhibitor_v1", 1, "destroy:", "");
        define("wp_cursor_shape_manager_v1", 2,
                "destroy: get_pointer:no:wp_cursor_shape_device_v1:wl_pointer get_tablet_tool_v2:no:wp_cursor_shape_device_v1:zwp_tablet_tool_v2",
                "");
        define("wp_cursor_shape_device_v1", 2,
                "destroy: set_shape:uu",
                "");
        define("zxdg_decoration_manager_v1", 2,
                "destroy: get_toplevel_decoration:no:zxdg_toplevel_decoration_v1:xdg_toplevel",
                "");
        define("zxdg_toplevel_decoration_v1", 2,
                "destroy: set_mode:u unset_mode:",
                "configure:u");
        define("wp_color_manager_v1", 1,
                "destroy: get_output:no:wp_color_management_output_v1:wl_output "
                        + "get_surface:no:wp_color_management_surface_v1:wl_surface "
                        + "get_surface_feedback:no:wp_color_management_surface_feedback_v1:wl_surface "
                        + "create_icc_creator:n:wp_image_description_creator_icc_v1 "
                        + "create_parametric_creator:n:wp_image_description_creator_params_v1 "
                        + "create_windows_scrgb:n:wp_image_description_v1",
                "supported_intent:u supported_feature:u supported_tf_named:u supported_primaries_named:u done:");
        define("wp_color_management_output_v1", 1,
                "destroy: get_image_description:n:wp_image_description_v1",
                "image_description_changed:");
        define("wp_image_description_v1", 1,
                "destroy: get_information:n:wp_image_description_info_v1",
                "failed:us ready:u");
        define("wp_image_description_info_v1", 1,
                "",
                "done: icc_file:hu primaries:iiiiiiii primaries_named:u tf_power:u tf_named:u "
                        + "luminances:uuu target_primaries:iiiiiiii target_luminance:uu target_max_cll:u target_max_fall:u");
        define("wp_color_management_surface_v1", 1, "destroy:", "");
        define("wp_color_management_surface_feedback_v1", 1, "destroy:", "");
        define("wp_image_description_creator_icc_v1", 1, "", "");
        define("wp_image_description_creator_params_v1", 1, "", "");
        // Only the identity of the optional tablet tool argument is needed.
        define("zwp_tablet_tool_v2", 1, "", "");
        messages.forEach((name, tables) -> {
            var target = address(name);
            table(target, 12, 16, tables.getFirst());
            table(target, 24, 32, tables.getLast());
        });
    }

    /// Stable wire names.
    public @Unmodifiable Set<String> names() { return Set.copyOf(interfaces.keySet()); }

    /// Struct pointer for a known protocol.
    public MemorySegment address(String name) { return Objects.requireNonNull(interfaces.get(name), name); }

    /// Reserves a 40-byte wl_interface.
    private void define(String name, int version, String requests, String events) {
        var pointer = arena.allocate(40, 8);
        pointer.set(ADDRESS, 0, arena.allocateFrom(name));
        pointer.set(JAVA_INT, 8, version);
        interfaces.put(name, pointer);
        messages.put(name, List.of(requests, events));
    }

    /// Links one opcode-ordered wl_message array and its per-argument interface pointers.
    private void table(MemorySegment target, int countOffset, int tableOffset, String specs) {
        if (specs.isEmpty()) return;
        var entries = specs.split(" ");
        var array = arena.allocate(24L * entries.length, 8);
        target.set(JAVA_INT, countOffset, entries.length);
        target.set(ADDRESS, tableOffset, array);
        for (int index = 0; index < entries.length; index++) {
            var parts = entries[index].split(":", -1);
            long base = index * 24L;
            array.set(ADDRESS, base, arena.allocateFrom(parts[0]));
            array.set(ADDRESS, base + 8, arena.allocateFrom(parts[1]));
            var types = arena.allocate(ADDRESS, Math.max(1, parts[1].length()));
            array.set(ADDRESS, base + 16, types);
            int arg = 0, type = 2;
            for (char c : parts[1].toCharArray()) {
                if (!Character.isLetter(c)) continue;
                if (c == 'o' || c == 'n') {
                    String name = parts[type++];
                    if (!name.equals("-")) types.setAtIndex(ADDRESS, arg, address(name));
                }
                arg++;
            }
        }
    }
}
