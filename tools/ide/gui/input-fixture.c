/* Observable GTK input receiver for device testing. No host input automation. */
#include <gtk/gtk.h>
#include <stdio.h>
static int count;
static void clicked(GtkButton *button,gpointer unused) {char text[80];g_snprintf(text,sizeof text,"Count %d",++count);gtk_button_set_label(button,text);printf("CLICK %d\n",count);fflush(stdout);}
static void changed(GtkEditable *entry,gpointer unused) {printf("TEXT %s\n",gtk_entry_get_text(GTK_ENTRY(entry)));fflush(stdout);}
static void popup_closed(GtkDialog *dialog,gint response,gpointer unused) {printf("POPUP CLOSED\n");gtk_widget_destroy(GTK_WIDGET(dialog));}
static void popup(GtkButton *button,gpointer window) {
    GtkWidget *dialog=gtk_dialog_new_with_buttons("Verification popup",GTK_WINDOW(window),GTK_DIALOG_MODAL,"Close",GTK_RESPONSE_CLOSE,NULL);
    gtk_container_add(GTK_CONTAINER(gtk_dialog_get_content_area(GTK_DIALOG(dialog))),gtk_label_new("Popup verified"));
    gtk_window_set_default_size(GTK_WINDOW(dialog),320,160);g_signal_connect(dialog,"response",G_CALLBACK(popup_closed),NULL);
    gtk_widget_show_all(dialog);printf("POPUP OPEN\n");
}
static gboolean event(GtkWidget *widget,GdkEvent *e,gpointer unused) {
    switch(e->type) {
        case GDK_BUTTON_PRESS:case GDK_BUTTON_RELEASE:case GDK_2BUTTON_PRESS:
            printf("BUTTON %d %u %.0f %.0f\n",e->type,e->button.button,e->button.x,e->button.y);break;
        case GDK_MOTION_NOTIFY:printf("MOTION %.0f %.0f %u\n",e->motion.x,e->motion.y,e->motion.state);break;
        case GDK_SCROLL:printf("SCROLL %d %.2f %.2f\n",e->scroll.direction,e->scroll.delta_x,e->scroll.delta_y);break;
        case GDK_TOUCH_BEGIN:case GDK_TOUCH_UPDATE:case GDK_TOUCH_END:case GDK_TOUCH_CANCEL:
            printf("TOUCH %d %.0f %.0f\n",e->type,e->touch.x,e->touch.y);break;
        case GDK_KEY_PRESS:case GDK_KEY_RELEASE:printf("KEY %d %u %u\n",e->type,e->key.keyval,e->key.state);break;
        default:return FALSE;
    }
    fflush(stdout);return FALSE;
}
int main(int argc,char **argv) {
    setvbuf(stdout,NULL,_IONBF,0);gtk_init(&argc,&argv);
    GtkWidget *window=gtk_window_new(GTK_WINDOW_TOPLEVEL);gtk_window_set_title(GTK_WINDOW(window),"Agent GUI input fixture");
    gtk_window_set_decorated(GTK_WINDOW(window),FALSE);gtk_window_set_default_size(GTK_WINDOW(window),800,600);gtk_window_move(GTK_WINDOW(window),0,0);
    GtkWidget *fixed=gtk_fixed_new();gtk_container_add(GTK_CONTAINER(window),fixed);
    GtkWidget *button=gtk_button_new_with_label("Count 0");gtk_widget_set_size_request(button,160,60);gtk_fixed_put(GTK_FIXED(fixed),button,40,40);g_signal_connect(button,"clicked",G_CALLBACK(clicked),NULL);
    GtkWidget *entry=gtk_entry_new();gtk_widget_set_size_request(entry,500,60);gtk_fixed_put(GTK_FIXED(fixed),entry,40,150);g_signal_connect(entry,"changed",G_CALLBACK(changed),NULL);
    GtkWidget *open=gtk_button_new_with_label("Popup");gtk_widget_set_size_request(open,160,60);gtk_fixed_put(GTK_FIXED(fixed),open,580,150);g_signal_connect(open,"clicked",G_CALLBACK(popup),window);
    GtkWidget *area=gtk_drawing_area_new();gtk_widget_set_size_request(area,760,280);gtk_fixed_put(GTK_FIXED(fixed),area,20,280);
    gtk_widget_add_events(area,GDK_ALL_EVENTS_MASK);g_signal_connect(area,"event",G_CALLBACK(event),NULL);
    g_signal_connect(window,"key-press-event",G_CALLBACK(event),NULL);g_signal_connect(window,"key-release-event",G_CALLBACK(event),NULL);
    g_signal_connect(window,"destroy",G_CALLBACK(gtk_main_quit),NULL);gtk_widget_show_all(window);gtk_main();return 0;
}
