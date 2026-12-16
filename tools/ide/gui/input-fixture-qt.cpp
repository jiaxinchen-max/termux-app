// Observable Qt receiver, using the same guest coordinates as the GTK fixture.
#include <QApplication>
#include <QWidget>
#include <QPushButton>
#include <QLineEdit>
#include <QDialog>
#include <QLabel>
#include <QEvent>
#include <QMouseEvent>
#include <QKeyEvent>
#include <QTouchEvent>
#include <QWheelEvent>
#include <cstdio>
class Receiver:public QWidget {
public:
 Receiver(QWidget *parent):QWidget(parent){setAttribute(Qt::WA_AcceptTouchEvents);setMouseTracking(true);}
 bool event(QEvent *e)override{
  if(e->type()==QEvent::MouseButtonPress||e->type()==QEvent::MouseButtonRelease||e->type()==QEvent::MouseButtonDblClick){auto *m=static_cast<QMouseEvent*>(e);std::printf("BUTTON %d %d %.0f %.0f\n",int(e->type()),int(m->button()),m->position().x(),m->position().y());}
  if(e->type()==QEvent::MouseMove){auto *m=static_cast<QMouseEvent*>(e);std::printf("MOTION %.0f %.0f %d\n",m->position().x(),m->position().y(),int(m->buttons()));}
  if(e->type()==QEvent::Wheel){auto *w=static_cast<QWheelEvent*>(e);std::printf("SCROLL %d %d\n",w->angleDelta().x(),w->angleDelta().y());}
  if(e->type()==QEvent::TouchBegin||e->type()==QEvent::TouchUpdate||e->type()==QEvent::TouchEnd){std::printf("TOUCH %d\n",int(e->type()));e->accept();return true;}
  return QWidget::event(e);
 }
};
int main(int argc,char **argv){
 setvbuf(stdout,nullptr,_IONBF,0);QApplication app(argc,argv);QWidget window;window.setWindowFlags(Qt::FramelessWindowHint);window.setGeometry(0,0,800,600);
 QPushButton button("Count 0",&window);button.setGeometry(40,40,160,60);int count=0;
 QObject::connect(&button,&QPushButton::clicked,[&]{button.setText(QString("Count %1").arg(++count));std::printf("CLICK %d\n",count);});
 QLineEdit entry(&window);entry.setGeometry(40,150,500,60);QObject::connect(&entry,&QLineEdit::textChanged,[&](const QString &text){std::printf("TEXT %s\n",text.toUtf8().constData());});
 QPushButton open("Popup",&window);open.setGeometry(580,150,160,60);
 QObject::connect(&open,&QPushButton::clicked,[&]{QDialog dialog(&window);dialog.resize(320,160);QLabel label("Popup verified",&dialog);label.setGeometry(40,40,240,40);std::printf("POPUP OPEN\n");dialog.exec();std::printf("POPUP CLOSED\n");});
 Receiver area(&window);area.setGeometry(20,280,760,280);window.show();return app.exec();
}
