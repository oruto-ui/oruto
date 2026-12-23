/// Optional live inspection and application remount support.
module cloud.oruto.devtools {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.core;
    requires cloud.oruto.widgets;

    exports cloud.oruto.devtools;
    exports cloud.oruto.devtools.ui;
    exports cloud.oruto.devtools.reload;
}
