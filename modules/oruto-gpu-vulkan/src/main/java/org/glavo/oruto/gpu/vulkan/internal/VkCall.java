package org.glavo.oruto.gpu.vulkan.internal;

import java.lang.foreign.*;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.*;

/// Vulkan 64-bit ABI signatures shared by native dispatch and AOT metadata.
@NotNullByDefault
public enum VkCall {
    /// vkGetInstanceProcAddr.
    INSTANCE_PROC("vkGetInstanceProcAddr", "ppp"),
    /// Linear row layout.
    GET_IMAGE_SUBRESOURCE_LAYOUT("vkGetImageSubresourceLayout", "vpppp"),
    /// DMA-BUF export.
    GET_MEMORY_FD("vkGetMemoryFdKHR", "ippp"),
    /// External image support.
    IMAGE_FORMAT_PROPERTIES("vkGetPhysicalDeviceImageFormatProperties2", "ippp"),
    /// POSIX descriptor release.
    POSIX_CLOSE("close", "ii"),
    /// POSIX descriptor duplication.
    POSIX_DUP("dup", "ii"),
    /// Compatible memory types of an external allocation.
    MEMORY_FD_PROPERTIES("vkGetMemoryFdPropertiesKHR", "ipiip"),
    /// vkGetDeviceProcAddr.
    DEVICE_PROC("vkGetDeviceProcAddr", "ppp"),
    /// vkCreateInstance.
    CREATE_INSTANCE("vkCreateInstance", "ippp"),
    /// vkEnumerateInstanceExtensionProperties.
    INSTANCE_EXTENSIONS("vkEnumerateInstanceExtensionProperties", "ippp"),
    /// vkEnumerateInstanceLayerProperties.
    LAYERS("vkEnumerateInstanceLayerProperties", "ipp"),
    /// vkDestroyInstance.
    DESTROY_INSTANCE("vkDestroyInstance", "vpp"),
    /// vkEnumeratePhysicalDevices.
    PHYSICAL_DEVICES("vkEnumeratePhysicalDevices", "ippp"),
    /// vkGetPhysicalDeviceProperties.
    PROPERTIES("vkGetPhysicalDeviceProperties", "vpp"),
    /// vkGetPhysicalDeviceMemoryProperties.
    MEMORY_PROPERTIES("vkGetPhysicalDeviceMemoryProperties", "vpp"),
    /// vkGetPhysicalDeviceFeatures.
    FEATURES("vkGetPhysicalDeviceFeatures", "vpp"),
    /// vkGetPhysicalDeviceQueueFamilyProperties.
    FAMILIES("vkGetPhysicalDeviceQueueFamilyProperties", "vppp"),
    /// vkGetPhysicalDeviceWin32PresentationSupportKHR.
    WIN_PRESENT("vkGetPhysicalDeviceWin32PresentationSupportKHR", "ipi"),
    /// vkEnumerateDeviceExtensionProperties.
    DEVICE_EXTENSIONS("vkEnumerateDeviceExtensionProperties", "ipppp"),
    /// vkCreateDevice.
    CREATE_DEVICE("vkCreateDevice", "ipppp"),
    /// vkDestroyDevice.
    DESTROY_DEVICE("vkDestroyDevice", "vpp"),
    /// vkGetDeviceQueue.
    GET_QUEUE("vkGetDeviceQueue", "vpiip"),
    /// vkDeviceWaitIdle.
    DEVICE_IDLE("vkDeviceWaitIdle", "ip"),
    /// vkEndCommandBuffer.
    END_COMMAND_BUFFER("vkEndCommandBuffer", "ip"),
    /// vkResetFences.
    RESET_FENCES("vkResetFences", "ipip"),
    /// vkWaitForFences.
    WAIT_FENCES("vkWaitForFences", "ipipil"),
    /// vkGetFenceStatus.
    FENCE_STATUS("vkGetFenceStatus", "ipp"),
    /// vkQueueSubmit.
    QUEUE_SUBMIT("vkQueueSubmit", "ipipp"),
    /// vkCreateImage.
    CREATE_IMAGE("vkCreateImage", "ipppp"),
    /// vkDestroyImage.
    DESTROY_IMAGE("vkDestroyImage", "vppp"),
    /// vkGetImageMemoryRequirements.
    IMAGE_REQUIREMENTS("vkGetImageMemoryRequirements", "vppp"),
    /// vkBindImageMemory.
    BIND_IMAGE("vkBindImageMemory", "ipppl"),
    /// vkCreateImageView.
    CREATE_VIEW("vkCreateImageView", "ipppp"),
    /// vkDestroyImageView.
    DESTROY_VIEW("vkDestroyImageView", "vppp"),
    /// vkCreateFramebuffer.
    CREATE_FRAMEBUFFER("vkCreateFramebuffer", "ipppp"),
    /// vkDestroyFramebuffer.
    DESTROY_FRAMEBUFFER("vkDestroyFramebuffer", "vppp"),
    /// vkCmdPipelineBarrier.
    BARRIER("vkCmdPipelineBarrier", "vpiiiipipip"),
    /// vkCmdCopyBufferToImage.
    UPLOAD("vkCmdCopyBufferToImage", "vpppiip"),
    /// vkCmdCopyImageToBuffer.
    READ("vkCmdCopyImageToBuffer", "vppipip"),
    /// vkCmdCopyImage.
    COPY("vkCmdCopyImage", "vppipiip"),
    /// GetModuleHandleW.
    GET_MODULE_HANDLE("GetModuleHandleW", "pp"),
    /// vkCreateWin32SurfaceKHR.
    CREATE_WIN32_SURFACE("vkCreateWin32SurfaceKHR", "ipppp"),
    /// Creates a surface borrowing an Android native window.
    CREATE_ANDROID_SURFACE("vkCreateAndroidSurfaceKHR", "ipppp"),
    /// vkCreateXcbSurfaceKHR.
    CREATE_XCB_SURFACE("vkCreateXcbSurfaceKHR", "ipppp"),
    /// vkCreateWaylandSurfaceKHR.
    CREATE_WAYLAND_SURFACE("vkCreateWaylandSurfaceKHR", "ipppp"),
    /// vkCreateMetalSurfaceEXT.
    CREATE_METAL_SURFACE("vkCreateMetalSurfaceEXT", "ipppp"),
    /// vkDestroySurfaceKHR.
    DESTROY_SURFACE("vkDestroySurfaceKHR", "vppp"),
    /// vkGetPhysicalDeviceSurfaceSupportKHR.
    GET_SURFACE_SUPPORT("vkGetPhysicalDeviceSurfaceSupportKHR", "ipipp"),
    /// vkGetPhysicalDeviceSurfaceCapabilitiesKHR.
    GET_SURFACE_CAPABILITIES("vkGetPhysicalDeviceSurfaceCapabilitiesKHR", "ippp"),
    /// vkGetPhysicalDeviceSurfaceFormatsKHR.
    GET_SURFACE_FORMATS("vkGetPhysicalDeviceSurfaceFormatsKHR", "ipppp"),
    /// vkGetPhysicalDeviceSurfacePresentModesKHR.
    GET_PRESENT_MODES("vkGetPhysicalDeviceSurfacePresentModesKHR", "ipppp"),
    /// vkCreateSwapchainKHR.
    CREATE_SWAPCHAIN("vkCreateSwapchainKHR", "ipppp"),
    /// vkDestroySwapchainKHR.
    DESTROY_SWAPCHAIN("vkDestroySwapchainKHR", "vppp"),
    /// vkGetSwapchainImagesKHR.
    GET_SWAPCHAIN_IMAGES("vkGetSwapchainImagesKHR", "ipppp"),
    /// vkAcquireNextImageKHR.
    ACQUIRE_NEXT_IMAGE("vkAcquireNextImageKHR", "ipplppp"),
    /// vkQueuePresentKHR.
    QUEUE_PRESENT("vkQueuePresentKHR", "ipp"),
    /// vkCreateSemaphore.
    CREATE_SEMAPHORE("vkCreateSemaphore", "ipppp"),
    /// vkDestroySemaphore.
    DESTROY_SEMAPHORE("vkDestroySemaphore", "vppp"),
    /// vkCreateDescriptorSetLayout.
    CREATE_DESCRIPTOR_SET_LAYOUT("vkCreateDescriptorSetLayout", "ipppp"),
    /// vkDestroyDescriptorSetLayout.
    DESTROY_DESCRIPTOR_SET_LAYOUT("vkDestroyDescriptorSetLayout", "vppp"),
    /// vkCreatePipelineLayout.
    CREATE_PIPELINE_LAYOUT("vkCreatePipelineLayout", "ipppp"),
    /// vkDestroyPipelineLayout.
    DESTROY_PIPELINE_LAYOUT("vkDestroyPipelineLayout", "vppp"),
    /// vkCreateRenderPass.
    CREATE_RENDER_PASS("vkCreateRenderPass", "ipppp"),
    /// vkDestroyRenderPass.
    DESTROY_RENDER_PASS("vkDestroyRenderPass", "vppp"),
    /// vkCreateSampler.
    CREATE_SAMPLER("vkCreateSampler", "ipppp"),
    /// vkDestroySampler.
    DESTROY_SAMPLER("vkDestroySampler", "vppp"),
    /// vkCreateShaderModule.
    CREATE_SHADER_MODULE("vkCreateShaderModule", "ipppp"),
    /// vkDestroyShaderModule.
    DESTROY_SHADER_MODULE("vkDestroyShaderModule", "vppp"),
    /// vkCreatePipelineCache.
    CREATE_PIPELINE_CACHE("vkCreatePipelineCache", "ipppp"),
    /// vkDestroyPipelineCache.
    DESTROY_PIPELINE_CACHE("vkDestroyPipelineCache", "vppp"),
    /// vkGetPipelineCacheData.
    GET_PIPELINE_CACHE_DATA("vkGetPipelineCacheData", "ipppp"),
    /// vkCreateGraphicsPipelines.
    CREATE_GRAPHICS_PIPELINES("vkCreateGraphicsPipelines", "ippippp"),
    /// vkDestroyPipeline.
    DESTROY_PIPELINE("vkDestroyPipeline", "vppp"),
    /// vkCreateBuffer.
    CREATE_BUFFER("vkCreateBuffer", "ipppp"),
    /// vkDestroyBuffer.
    DESTROY_BUFFER("vkDestroyBuffer", "vppp"),
    /// vkGetBufferMemoryRequirements.
    GET_BUFFER_MEMORY_REQUIREMENTS("vkGetBufferMemoryRequirements", "vppp"),
    /// vkAllocateMemory.
    ALLOCATE_MEMORY("vkAllocateMemory", "ipppp"),
    /// vkFreeMemory.
    FREE_MEMORY("vkFreeMemory", "vppp"),
    /// vkBindBufferMemory.
    BIND_BUFFER_MEMORY("vkBindBufferMemory", "ipppl"),
    /// vkMapMemory.
    MAP_MEMORY("vkMapMemory", "ippllip"),
    /// vkUnmapMemory.
    UNMAP_MEMORY("vkUnmapMemory", "vpp"),
    /// vkCreateCommandPool.
    CREATE_COMMAND_POOL("vkCreateCommandPool", "ipppp"),
    /// vkDestroyCommandPool.
    DESTROY_COMMAND_POOL("vkDestroyCommandPool", "vppp"),
    /// vkResetCommandPool.
    RESET_COMMAND_POOL("vkResetCommandPool", "ippi"),
    /// vkAllocateCommandBuffers.
    ALLOCATE_COMMAND_BUFFERS("vkAllocateCommandBuffers", "ippp"),
    /// vkCreateFence.
    CREATE_FENCE("vkCreateFence", "ipppp"),
    /// vkDestroyFence.
    DESTROY_FENCE("vkDestroyFence", "vppp"),
    /// vkBeginCommandBuffer.
    BEGIN_COMMAND_BUFFER("vkBeginCommandBuffer", "ipp"),
    /// vkCreateDescriptorPool.
    CREATE_DESCRIPTOR_POOL("vkCreateDescriptorPool", "ipppp"),
    /// vkDestroyDescriptorPool.
    DESTROY_DESCRIPTOR_POOL("vkDestroyDescriptorPool", "vppp"),
    /// vkResetDescriptorPool.
    RESET_DESCRIPTOR_POOL("vkResetDescriptorPool", "ippi"),
    /// vkAllocateDescriptorSets.
    ALLOCATE_DESCRIPTOR_SETS("vkAllocateDescriptorSets", "ippp"),
    /// vkUpdateDescriptorSets.
    UPDATE_DESCRIPTOR_SETS("vkUpdateDescriptorSets", "vpipip"),
    /// vkCmdBeginRenderPass.
    CMD_BEGIN_RENDER_PASS("vkCmdBeginRenderPass", "vppi"),
    /// vkCmdEndRenderPass.
    CMD_END_RENDER_PASS("vkCmdEndRenderPass", "vp"),
    /// vkCmdSetViewport.
    CMD_SET_VIEWPORT("vkCmdSetViewport", "vpiip"),
    /// vkCmdSetScissor.
    CMD_SET_SCISSOR("vkCmdSetScissor", "vpiip"),
    /// vkCmdBindPipeline.
    CMD_BIND_PIPELINE("vkCmdBindPipeline", "vpip"),
    /// vkCmdBindDescriptorSets.
    CMD_BIND_DESCRIPTOR_SETS("vkCmdBindDescriptorSets", "vpipiipip"),
    /// vkCmdBindVertexBuffers.
    CMD_BIND_VERTEX_BUFFERS("vkCmdBindVertexBuffers", "vpiipp"),
    /// vkCmdBindIndexBuffer.
    CMD_BIND_INDEX_BUFFER("vkCmdBindIndexBuffer", "vppli"),
    /// vkCmdDraw.
    CMD_DRAW("vkCmdDraw", "vpiiii"),
    /// vkCmdDrawIndexed.
    CMD_DRAW_INDEXED("vkCmdDrawIndexed", "vpiiiii");

    /// Exported name or dispatch key.
    final String symbol;
    /// Native return and parameter layouts.
    final FunctionDescriptor signature;

    /// Decodes a compact signature, starting with the return type.
    VkCall(String symbol, String code) {
        this.symbol = symbol;
        var args = new MemoryLayout[code.length() - 1];
        for (int n = 0; n < args.length; n++) args[n] = layout(code.charAt(n + 1));
        signature = code.startsWith("v") ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// Handles are pointer-sized on the supported ABIs.
    private static MemoryLayout layout(char type) {
        return switch (type) {
            case 'p' -> ADDRESS;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            default -> throw new IllegalArgumentException();
        };
    }

    /// Instance extensions cannot be looked up through the device dispatch table.
    boolean instanceLevel() {
        return switch (this) {
            case INSTANCE_PROC, IMAGE_FORMAT_PROPERTIES, DEVICE_PROC, CREATE_INSTANCE, INSTANCE_EXTENSIONS, LAYERS,
                    DESTROY_INSTANCE, PHYSICAL_DEVICES, PROPERTIES, MEMORY_PROPERTIES, FEATURES,
                    FAMILIES, WIN_PRESENT, DEVICE_EXTENSIONS, CREATE_DEVICE, CREATE_WIN32_SURFACE, CREATE_ANDROID_SURFACE,
                    CREATE_XCB_SURFACE, CREATE_WAYLAND_SURFACE, CREATE_METAL_SURFACE, DESTROY_SURFACE,
                    GET_SURFACE_SUPPORT, GET_SURFACE_CAPABILITIES, GET_SURFACE_FORMATS, GET_PRESENT_MODES -> true;
            default -> false;
        };
    }

    /// Canonical metadata generated from the actual argument layouts.
    public static String metadata() {
        var signatures = new LinkedHashSet<String>();
        for (var call : values()) {
            var type = call.signature.returnLayout().map(VkCall::type).orElse("void");
            var args = call.signature.argumentLayouts().stream().map(VkCall::type)
                    .map(t -> "\"" + t + "\"").collect(Collectors.joining(", "));
            signatures.add("      {\"returnType\": \"" + type + "\", \"parameterTypes\": [" + args + "]}");
        }
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", signatures) + "\n    ]\n  }\n}\n";
    }

    /// Canonical C type for this ABI.
    private static String type(MemoryLayout layout) {
        if (layout.equals(ADDRESS)) return "void*";
        if (layout.equals(JAVA_INT)) return "int";
        if (layout.equals(JAVA_LONG)) return "long long";
        throw new IllegalArgumentException(layout.toString());
    }
}
