#include <QApplication>
#include <QDebug>
#include <QWidget>
#include "ui_main.h"

int main(int argc, char **argv) {
    QApplication application(argc, argv);
    QWidget window;
    Ui::MainForm ui;
    ui.setupUi(&window);
    QObject::connect(ui.button, &QPushButton::clicked, [&ui] {
        ui.button->setText("Hello from Qt!");
        qInfo("Qt button clicked");
    });
    window.show();
    return application.exec();
}
