#include <gtk/gtk.h>
#include <stdio.h>
#include <string.h>

static GtkWidget *entry, *area;
static guint pending;
static int color;
static gboolean present(gpointer ignored) {
    pending=0;
    const char *text=gtk_entry_get_text(GTK_ENTRY(entry));
    printf("INPUT_BUFFER:%s\n",text);fflush(stdout);
    color=strcmp(text,"mean(L1)")==0?1:2;
    gtk_widget_queue_draw(area);
    return G_SOURCE_REMOVE;
}
static void changed(GtkEditable *editable,gpointer ignored) {
    if(pending)g_source_remove(pending);
    pending=g_timeout_add(700,present,NULL);
}
static gboolean draw(GtkWidget *widget,cairo_t *cr,gpointer ignored) {
    cairo_set_source_rgb(cr,color==0,color==1,color==2);cairo_paint(cr);return FALSE;
}
int main(int argc,char **argv) {
    gtk_init(&argc,&argv);
    GtkWidget *window=gtk_window_new(GTK_WINDOW_TOPLEVEL),*box=gtk_box_new(GTK_ORIENTATION_VERTICAL,0);
    entry=gtk_entry_new();area=gtk_drawing_area_new();
    /* The focused entry accepts real input but cannot change pixels before the delayed draw. */
    gtk_widget_set_opacity(entry,0);
    gtk_box_pack_start(GTK_BOX(box),entry,FALSE,FALSE,0);gtk_box_pack_start(GTK_BOX(box),area,TRUE,TRUE,0);
    gtk_container_add(GTK_CONTAINER(window),box);gtk_window_set_default_size(GTK_WINDOW(window),600,400);
    g_signal_connect(entry,"changed",G_CALLBACK(changed),NULL);g_signal_connect(area,"draw",G_CALLBACK(draw),NULL);
    g_signal_connect(window,"destroy",G_CALLBACK(gtk_main_quit),NULL);
    gtk_widget_show_all(window);gtk_widget_grab_focus(entry);gtk_main();return 0;
}
