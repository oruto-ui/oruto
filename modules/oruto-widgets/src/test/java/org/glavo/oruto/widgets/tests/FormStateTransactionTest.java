package org.glavo.oruto.widgets.tests;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.FieldValidationStatus;
import org.glavo.oruto.widgets.FieldValidator;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.FormFieldWidget;
import org.glavo.oruto.widgets.FormState;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.ValidationTrigger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link FormState}, {@link FormFieldState}, sync/cross-field/async validation,
/// debounce cancellation, rollback, and {@link FormField} blur integration.
@NotNullByDefault
final class FormStateTransactionTest {
    /// Dirty tracking follows manual revert, commit promotes baseline, and rollback restores all fields.
    @Test void dirtyTrackingCommitAndRollback() {
        try (var form = FormState.create()) {
            var name = form.textField("name", "Ada");
            var age = form.field("age", 30);

            assertFalse(form.dirty().peek());
            assertEquals(0, form.dirtyCount().peek());

            name.value().set("Grace");
            assertTrue(name.dirty().peek());
            assertTrue(form.dirty().peek());
            assertEquals(1, form.dirtyCount().peek());

            // Reverting manually back to baseline clears dirty.
            name.value().set("Ada");
            assertFalse(name.dirty().peek());
            assertFalse(form.dirty().peek());

            name.value().set("Grace");
            age.value().set(35);
            assertEquals(2, form.dirtyCount().peek());

            // Commit promotes baseline and clears dirty.
            assertTrue(form.commit());
            assertFalse(form.dirty().peek());
            assertEquals("Grace", name.initialValue().peek());
            assertEquals(35, age.initialValue().peek());

            // Subsequent edit rolls back to committed baseline.
            name.value().set("Changed");
            age.value().set(99);
            form.rollback();
            assertEquals("Grace", name.value().peek());
            assertEquals(35, age.value().peek());
            assertFalse(form.dirty().peek());
            assertFalse(name.touched().peek());
        }
    }

    /// Cross-field validators attach errors to target fields and clear when either field fixes the invariant.
    @Test void crossFieldValidationTargetsSpecificFieldAndClearsReactively() {
        try (var form = FormState.create()) {
            var password = form.textField("password", "secret123");
            var confirm = form.textField("confirm", "secret123");
            form.validator(ctx -> {
                if (!Objects.equals(ctx.get(password), ctx.get(confirm))) {
                    ctx.addFieldError(confirm, "Passwords must match");
                }
            });

            confirm.value().set("other");
            assertEquals(FieldValidationStatus.INVALID, confirm.status().peek());
            assertEquals("Passwords must match", confirm.firstError().peek());
            assertFalse(form.valid().peek());
            assertFalse(form.canSubmit().peek());
            assertFalse(form.commit());

            // Fixing password clears confirm's targeted cross-field error.
            password.value().set("other");
            assertEquals(FieldValidationStatus.VALID, confirm.status().peek());
            assertNull(confirm.firstError().peek());
            assertTrue(form.valid().peek());
            assertTrue(form.commit());
        }
    }

    /// ON_BLUR waits for touch/blur and ON_SUBMIT waits for explicit validation or commit.
    @Test void validationTriggersRespectOnBlurAndOnSubmit() {
        try (var form = FormState.create()) {
            var blurField = form.textField("email", "")
                    .trigger(ValidationTrigger.ON_BLUR)
                    .validator(FieldValidator.required("Email required"));
            var submitField = form.textField("code", "")
                    .trigger(ValidationTrigger.ON_SUBMIT)
                    .validator(FieldValidator.minLength(4, "Min 4 chars"));

            blurField.value().set(" ");
            submitField.value().set("ab");
            assertEquals(FieldValidationStatus.VALID, blurField.status().peek());
            assertEquals(FieldValidationStatus.VALID, submitField.status().peek());

            blurField.markTouched();
            assertEquals(FieldValidationStatus.INVALID, blurField.status().peek());
            assertEquals("Email required", blurField.firstError().peek());
            assertEquals(FieldValidationStatus.VALID, submitField.status().peek());

            assertFalse(form.validateSync());
            assertEquals(FieldValidationStatus.INVALID, submitField.status().peek());
            assertEquals("Min 4 chars", submitField.firstError().peek());

            blurField.value().set("a@b.com");
            submitField.value().set("abcd");
            assertTrue(form.commit());
        }
    }

    /// Async validation debounces rapid typing, rejects out-of-order stale results, and cancels on rollback.
    @Test void asyncValidationDebounceOutOfOrderAndRollback() {
        var root = ColumnWidget.create();
        var calls = new AtomicInteger();
        var pendingFirst = new AtomicReference<CompletableFuture<@Nullable String>>();
        var pendingSecond = new AtomicReference<CompletableFuture<@Nullable String>>();
        var tokenFirst = new AtomicReference<CancellationToken>();

        try (var host = HeadlessTestPlatform.create(new Size(240f, 120f), 1f, Color.WHITE);
             var form = FormState.create()) {
            form.bindTo(root);
            host.mount(root);
            var ui = host.runtime();
            var username = form.textField("username", "")
                    .validator(FieldValidator.required("Required"))
                    .asyncValidator(Duration.ofMillis(250), (value, token) -> {
                        int n = calls.incrementAndGet();
                        var future = new CompletableFuture<@Nullable String>();
                        if (n == 1) {
                            tokenFirst.set(token);
                            pendingFirst.set(future);
                        } else {
                            pendingSecond.set(future);
                        }
                        return future;
                    });

            // Rapid typing resets debounce without calling validator early.
            username.value().set("a");
            assertEquals(FieldValidationStatus.PENDING, username.status().peek());
            assertFalse(form.canSubmit().peek());
            host.advanceTime(Duration.ofMillis(100));
            username.value().set("al");
            host.advanceTime(Duration.ofMillis(100));
            username.value().set("alice");
            host.advanceTime(Duration.ofMillis(249));
            assertEquals(0, calls.get());

            host.advanceTime(Duration.ofMillis(2));
            assertEquals(1, calls.get());
            assertNotNull(pendingFirst.get());

            // Superseded edit cancels first token and starts second after debounce.
            username.value().set("alice2");
            assertTrue(tokenFirst.get().isCancelled());
            host.advanceTime(Duration.ofMillis(260));
            assertEquals(2, calls.get());

            // Second resolves VALID first, then slow first resolves INVALID and MUST be ignored.
            pendingSecond.get().complete(null);
            host.commit();
            assertEquals(FieldValidationStatus.VALID, username.status().peek());
            assertNull(username.firstError().peek());
            assertTrue(form.canSubmit().peek());

            pendingFirst.get().complete("Already taken");
            host.commit();
            assertEquals(FieldValidationStatus.VALID, username.status().peek());
            assertNull(username.firstError().peek());

            // Rollback cancels in-flight async validation cleanly.
            username.value().set("bob");
            host.advanceTime(Duration.ofMillis(260));
            assertEquals(3, calls.get());
            form.rollback();
            assertEquals("", username.value().peek());
            assertFalse(form.validating().peek());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// commitAsync awaits async validation and commits only when valid.
    @Test void commitAsyncWaitsAndCommitsAtomically() {
        var root = ColumnWidget.create();
        var pending = new AtomicReference<CompletableFuture<@Nullable String>>();
        try (var host = HeadlessTestPlatform.create(new Size(240f, 120f), 1f, Color.WHITE);
             var form = FormState.create()) {
            form.bindTo(root);
            host.mount(root);
            var slug = form.textField("slug", "init")
                    .asyncValidator((value, _) -> {
                        var future = new CompletableFuture<@Nullable String>();
                        pending.set(future);
                        return future;
                    });
            slug.value().set("ready");
            var commitFuture = form.commitAsync();
            assertFalse(commitFuture.isDone());
            assertTrue(form.dirty().peek());

            pending.get().complete(null);
            host.commit();
            assertTrue(commitFuture.getNow(false));
            assertFalse(form.dirty().peek());
            assertEquals("ready", slug.initialValue().peek());
        }
    }

    /// FormField and FormFieldWidget auto-wire firstError() and mark touched on focus blur.
    @Test void formFieldIntegratesBlurTouchAndFirstError() {
        try (var form = FormState.create()) {
            var email = form.textField("email", "")
                    .trigger(ValidationTrigger.ON_BLUR)
                    .validator(FieldValidator.required("Missing email"));
            var inputA = TextInput.create();
            var inputB = TextInput.create();
            var fieldWidget = FormFieldWidget.of("Email", email, inputA);
            var declField = FormField.of("Backup", email, TextField.of(""));

            var root = ColumnWidget.create().gap(8).children(fieldWidget, declField.materialize(), inputB);
            try (var host = HeadlessTestPlatform.create(new Size(320f, 200f), 1f, Color.WHITE)) {
                host.mount(root);
                var fm = host.runtime().focusManager();
                assertTrue(fm.requestFocus(new FocusTarget(inputA), FocusOrigin.KEYBOARD));
                assertFalse(email.touched().peek());
                assertNull(email.firstError().peek());

                // Blurring inputA marks email touched and publishes validation error.
                assertTrue(fm.requestFocus(new FocusTarget(inputB), FocusOrigin.KEYBOARD));
                assertTrue(email.touched().peek());
                assertEquals("Missing email", email.firstError().peek());
            }
        }
    }
}
