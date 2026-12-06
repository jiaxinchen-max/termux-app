#include <gtk/gtk.h>

static void clicked(GtkButton *button, gpointer data) {
    (void)data;
    gtk_button_set_label(button, "Hello from GTK!");
    g_print("GTK button clicked\n");
}

int main(int argc, char **argv) {
    gtk_init(&argc, &argv);
    GError *error = NULL;
    GtkBuilder *builder = gtk_builder_new();
    if (!gtk_builder_add_from_resource(builder, "/org/termux/ide/main.ui", &error)) {
        g_printerr("Cannot load main.ui: %s\n", error->message);
        g_error_free(error);
        g_object_unref(builder);
        return 1;
    }
    GtkWidget *window = GTK_WIDGET(gtk_builder_get_object(builder, "window"));
    GtkWidget *button = GTK_WIDGET(gtk_builder_get_object(builder, "button"));
    if (!GTK_IS_WINDOW(window) || !GTK_IS_BUTTON(button)) {
        g_printerr("main.ui must provide GtkWindow 'window' and GtkButton 'button'.\n");
        g_object_unref(builder);
        return 1;
    }
    g_signal_connect(window, "destroy", G_CALLBACK(gtk_main_quit), NULL);
    g_signal_connect(button, "clicked", G_CALLBACK(clicked), NULL);
    gtk_widget_show_all(window);
    gtk_main();
    g_object_unref(builder);
    return 0;
}
