package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.HyperlinkButtonWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.MultilineEditorControl;
import org.glavo.oruto.widgets.PinInputWidget;
import org.glavo.oruto.widgets.PipsPagerWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.widgets.RatingWidget;
import org.glavo.oruto.widgets.ScrollBarWidget;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable registry wiring all 30 lookless Microsoft Fluent 2 control skins.
@NotNullByDefault
final class Fluent2Skins {
    /// Shared skin registry across all Fluent 2 theme presets.
    static final SkinRegistry REGISTRY = SkinRegistry.EMPTY
            .with(ActionButtonWidget.class, Fluent2ActionButtonSkin::new)
            .with(HyperlinkButtonWidget.class, Fluent2HyperlinkButtonSkin::new)
            .with(ToggleButtonWidget.class, Fluent2ToggleButtonSkin::new)
            .with(SplitButtonWidget.Bar.class, Fluent2SplitButtonSkin::new)
            .with(IconButtonWidget.class, Fluent2IconButtonSkin::new)
            .with(Button.class, Fluent2CoreButtonSkin::new)
            .with(CheckboxWidget.class, Fluent2CheckboxSkin::new)
            .withRaw(RadioGroupWidget.class, Fluent2RadioGroupSkin::new)
            .with(ToggleSwitchWidget.class, Fluent2ToggleSwitchSkin::new)
            .with(SliderWidget.class, Fluent2SliderSkin::new)
            .with(ArcSliderWidget.class, Fluent2ArcSliderSkin::new)
            .with(RangeSlider.class, Fluent2RangeSliderSkin::new)
            .with(ProgressBarWidget.class, Fluent2ProgressBarSkin::new)
            .with(ProgressRingWidget.class, Fluent2ProgressRingSkin::new)
            .with(SpinnerWidget.class, Fluent2SpinnerSkin::new)
            .with(TextInput.class, Fluent2TextInputSkin::new)
            .withBase(MultilineEditorControl.class, Fluent2TextEditorSkin::new)
            .withRaw(TabsWidget.Bar.class, Fluent2TabsBarSkin::new)
            .withRaw(SegmentedControlWidget.class, Fluent2SegmentedControlSkin::new)
            .with(BadgeWidget.class, Fluent2BadgeSkin::new)
            .with(TagWidget.class, Fluent2TagSkin::new)
            .withRaw(ComboBoxWidget.class, Fluent2PopupChoiceSkin::new)
            .with(MenuWidget.class, Fluent2PopupChoiceSkin<MenuWidget>::new)
            .with(ScrollBarWidget.class, Fluent2ScrollBarSkin::new)
            .with(ButtonMatrixWidget.class, Fluent2ButtonMatrixSkin::new)
            .with(TimePickerWidget.Trigger.class, Fluent2TimePickerSkin::new)
            .with(RatingWidget.class, Fluent2RatingSkin::new)
            .with(PipsPagerWidget.class, Fluent2PipsPagerSkin::new)
            .with(PinInputWidget.class, Fluent2PinInputSkin::new)
            .withRaw(WheelPickerWidget.class, Fluent2WheelPickerSkin::new);

    /// Static registry holder only.
    private Fluent2Skins() {}
}
