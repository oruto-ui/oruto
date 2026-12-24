/// Spout2 shared-texture publication through the Windows kernel.
module cloud.oruto.output.spout {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;
    exports cloud.oruto.output.spout;
    provides cloud.oruto.spi.output.SharedTextureOutputProvider with cloud.oruto.output.spout.Spout2OutputProvider;
}
