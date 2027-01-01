/// Spout2 shared-texture publication through the Windows kernel.
module org.glavo.oruto.output.spout {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.spi;
    exports org.glavo.oruto.output.spout;
    provides org.glavo.oruto.spi.output.SharedTextureOutputProvider with org.glavo.oruto.output.spout.Spout2OutputProvider;
}
