/* Copyright 2015 Google Inc. All Rights Reserved.

      Distributed under MIT license.
      See org/glavo/oruto/font/BROTLI-LICENSE.txt.
*/

package org.glavo.oruto.font.internal.brotli;

import org.jetbrains.annotations.*;

/// Unchecked exception used internally.
@NotNullByDefault
class BrotliRuntimeException extends RuntimeException {

    BrotliRuntimeException(String message) {
        super(message);
    }
}
