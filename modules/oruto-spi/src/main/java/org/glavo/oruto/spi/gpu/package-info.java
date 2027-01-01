/// Portable GPU commands use top-left pixel coordinates and top-left UV (0, 0) to bottom-right (1, 1).
/// Drivers map to native NDC orientation and a normalized depth range of [0, 1].
@NotNullByDefault
package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;
