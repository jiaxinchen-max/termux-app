#include <gtk/gtk.h>
static gboolean draw(GtkWidget *widget, cairo_t *cr, gpointer ignored) {
    int width=gtk_widget_get_allocated_width(widget),height=gtk_widget_get_allocated_height(widget);
    for(int i=0;i<3;i++) {
        cairo_set_source_rgb(cr,i==0,i==1,i==2);
        cairo_rectangle(cr,i*width/3,0,width/3+1,height);cairo_fill(cr);
    }
    return FALSE;
}
int main(int argc,char **argv) {
    gtk_init(&argc,&argv);
    GtkWidget *window=gtk_window_new(GTK_WINDOW_TOPLEVEL),*area=gtk_drawing_area_new();
    gtk_window_set_title(GTK_WINDOW(window),"Agent screenshot RGB fixture");
    gtk_window_set_default_size(GTK_WINDOW(window),600,400);
    g_signal_connect(window,"destroy",G_CALLBACK(gtk_main_quit),NULL);
    g_signal_connect(area,"draw",G_CALLBACK(draw),NULL);
    gtk_container_add(GTK_CONTAINER(window),area);gtk_widget_show_all(window);gtk_main();return 0;
}
