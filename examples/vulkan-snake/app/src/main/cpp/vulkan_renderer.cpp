#include <vulkan/vulkan.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include "snake.h"

#ifndef SNAKE_BUILD_HOST
#define SNAKE_BUILD_HOST "NDK"
#endif
static pthread_mutex_t game_mutex=PTHREAD_MUTEX_INITIALIZER,render_mutex=PTHREAD_MUTEX_INITIALIZER;
static SnakeState game;
struct Lock { pthread_mutex_t *mutex;explicit Lock(pthread_mutex_t *m):mutex(m){pthread_mutex_lock(mutex);}~Lock(){pthread_mutex_unlock(mutex);} };
static int minimum(int a,int b){return a<b?a:b;}
static int maximum(int a,int b){return a>b?a:b;}
#define VK_OK(call) do { VkResult result=(call);if(result!=VK_SUCCESS){fail(#call,result);return false;} } while(0)

class Renderer {
public:
    VkInstance instance=VK_NULL_HANDLE;VkPhysicalDevice physical=VK_NULL_HANDLE;VkDevice device=VK_NULL_HANDLE;
    VkSurfaceKHR surface=VK_NULL_HANDLE;VkQueue queue=VK_NULL_HANDLE;uint32_t family=0;
    VkSwapchainKHR swapchain=VK_NULL_HANDLE;VkRenderPass pass=VK_NULL_HANDLE;VkCommandPool pool=VK_NULL_HANDLE;
    VkImage images[8]{};VkImageView views[8]{};VkFramebuffer targets[8]{};uint32_t count=0,slot=0;
    VkCommandBuffer commands[2]{};VkSemaphore available[2]{},finished[8]{};VkFence fences[2]{};
    ANativeWindow *window=nullptr;VkExtent2D extent{};VkFormat format=VK_FORMAT_UNDEFINED;
    uint64_t frames=0;uint32_t api=0;int board_x=0,board_y=0,cell=0,generation=0;
    char driver[VK_MAX_PHYSICAL_DEVICE_NAME_SIZE]="not initialized",error[256]="";
    bool fail(const char *call,VkResult result){snprintf(error,sizeof(error),"%s: %d",call,(int)result);__android_log_print(ANDROID_LOG_ERROR,"VulkanSnake","%s",error);return false;}
    bool init(JNIEnv *env,jobject java_surface){
        close();error[0]=0;frames=0;slot=0;
        window=ANativeWindow_fromSurface(env,java_surface);if(!window)return fail("ANativeWindow_fromSurface",VK_ERROR_SURFACE_LOST_KHR);
        const char *extensions[]={VK_KHR_SURFACE_EXTENSION_NAME,VK_KHR_ANDROID_SURFACE_EXTENSION_NAME};
        VkApplicationInfo app{};app.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO;app.pApplicationName="Rainbow Vulkan Snake";app.applicationVersion=1;app.apiVersion=VK_API_VERSION_1_0;
        VkInstanceCreateInfo create{};create.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;create.pApplicationInfo=&app;create.enabledExtensionCount=2;create.ppEnabledExtensionNames=extensions;VK_OK(vkCreateInstance(&create,nullptr,&instance));
        VkAndroidSurfaceCreateInfoKHR android{};android.sType=VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;android.window=window;VK_OK(vkCreateAndroidSurfaceKHR(instance,&android,nullptr,&surface));
        VkPhysicalDevice devices[16]{};uint32_t n=16;VK_OK(vkEnumeratePhysicalDevices(instance,&n,devices));
        for(uint32_t d=0;d<n&&!physical;d++){
            VkQueueFamilyProperties properties[32]{};uint32_t families=32;vkGetPhysicalDeviceQueueFamilyProperties(devices[d],&families,properties);
            for(uint32_t f=0;f<families;f++){VkBool32 present=VK_FALSE;vkGetPhysicalDeviceSurfaceSupportKHR(devices[d],f,surface,&present);if((properties[f].queueFlags&VK_QUEUE_GRAPHICS_BIT)&&present){physical=devices[d];family=f;break;}}
        }
        if(!physical)return fail("No Vulkan graphics/present queue",VK_ERROR_FEATURE_NOT_PRESENT);
        VkPhysicalDeviceProperties properties{};vkGetPhysicalDeviceProperties(physical,&properties);memcpy(driver,properties.deviceName,sizeof(driver));driver[sizeof(driver)-1]=0;api=properties.apiVersion;
        float priority=1.f;VkDeviceQueueCreateInfo q{};q.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;q.queueFamilyIndex=family;q.queueCount=1;q.pQueuePriorities=&priority;
        const char *device_extensions[]={VK_KHR_SWAPCHAIN_EXTENSION_NAME};VkDeviceCreateInfo dc{};dc.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;dc.queueCreateInfoCount=1;dc.pQueueCreateInfos=&q;dc.enabledExtensionCount=1;dc.ppEnabledExtensionNames=device_extensions;VK_OK(vkCreateDevice(physical,&dc,nullptr,&device));vkGetDeviceQueue(device,family,0,&queue);
        VkCommandPoolCreateInfo pc{};pc.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;pc.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;pc.queueFamilyIndex=family;VK_OK(vkCreateCommandPool(device,&pc,nullptr,&pool));
        VkCommandBufferAllocateInfo alloc{};alloc.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;alloc.commandPool=pool;alloc.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;alloc.commandBufferCount=2;VK_OK(vkAllocateCommandBuffers(device,&alloc,commands));
        VkSemaphoreCreateInfo sc{};sc.sType=VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;VkFenceCreateInfo fc{};fc.sType=VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;fc.flags=VK_FENCE_CREATE_SIGNALED_BIT;
        for(int i=0;i<2;i++){VK_OK(vkCreateSemaphore(device,&sc,nullptr,&available[i]));VK_OK(vkCreateFence(device,&fc,nullptr,&fences[i]));}
        if(!resize())return false;generation++;__android_log_print(ANDROID_LOG_INFO,"VulkanSnake","Vulkan ready: %s API %u.%u, build=%s",driver,VK_VERSION_MAJOR(api),VK_VERSION_MINOR(api),SNAKE_BUILD_HOST);return true;
    }
    void clear_swap(){
        if(!device)return;
        for(uint32_t i=0;i<8;i++){if(targets[i])vkDestroyFramebuffer(device,targets[i],nullptr);targets[i]=VK_NULL_HANDLE;if(views[i])vkDestroyImageView(device,views[i],nullptr);views[i]=VK_NULL_HANDLE;if(finished[i])vkDestroySemaphore(device,finished[i],nullptr);finished[i]=VK_NULL_HANDLE;}
        if(pass)vkDestroyRenderPass(device,pass,nullptr);pass=VK_NULL_HANDLE;if(swapchain)vkDestroySwapchainKHR(device,swapchain,nullptr);swapchain=VK_NULL_HANDLE;count=0;
    }
    bool resize(){
        VK_OK(vkDeviceWaitIdle(device));clear_swap();VkSurfaceCapabilitiesKHR caps{};VK_OK(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physical,surface,&caps));
        VkSurfaceFormatKHR formats[64]{};uint32_t n=64;VK_OK(vkGetPhysicalDeviceSurfaceFormatsKHR(physical,surface,&n,formats));if(!n)return fail("No surface format",VK_ERROR_FORMAT_NOT_SUPPORTED);
        VkSurfaceFormatKHR chosen=formats[0];for(uint32_t i=0;i<n;i++)if(formats[i].format==VK_FORMAT_R8G8B8A8_UNORM||formats[i].format==VK_FORMAT_B8G8R8A8_UNORM){chosen=formats[i];break;}
        format=chosen.format;extent=caps.currentExtent;
        if(extent.width==UINT32_MAX){extent.width=(uint32_t)maximum((int)caps.minImageExtent.width,minimum(ANativeWindow_getWidth(window),(int)caps.maxImageExtent.width));extent.height=(uint32_t)maximum((int)caps.minImageExtent.height,minimum(ANativeWindow_getHeight(window),(int)caps.maxImageExtent.height));}
        if(!extent.width||!extent.height)return fail("Empty surface",VK_ERROR_OUT_OF_DATE_KHR);
        uint32_t desired=caps.minImageCount+1;if(caps.maxImageCount&&desired>caps.maxImageCount)desired=caps.maxImageCount;if(desired>8)return fail("Too many swap images",VK_ERROR_INITIALIZATION_FAILED);
        VkCompositeAlphaFlagBitsKHR alpha=VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;if(!(caps.supportedCompositeAlpha&alpha))alpha=(VkCompositeAlphaFlagBitsKHR)(caps.supportedCompositeAlpha&(~caps.supportedCompositeAlpha+1));
        VkSwapchainCreateInfoKHR s{};s.sType=VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;s.surface=surface;s.minImageCount=desired;s.imageFormat=format;s.imageColorSpace=chosen.colorSpace;s.imageExtent=extent;s.imageArrayLayers=1;s.imageUsage=VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;s.imageSharingMode=VK_SHARING_MODE_EXCLUSIVE;s.preTransform=caps.currentTransform;s.compositeAlpha=alpha;s.presentMode=VK_PRESENT_MODE_FIFO_KHR;s.clipped=VK_TRUE;VK_OK(vkCreateSwapchainKHR(device,&s,nullptr,&swapchain));count=8;VK_OK(vkGetSwapchainImagesKHR(device,swapchain,&count,images));
        VkAttachmentDescription attachment{};attachment.format=format;attachment.samples=VK_SAMPLE_COUNT_1_BIT;attachment.loadOp=VK_ATTACHMENT_LOAD_OP_CLEAR;attachment.storeOp=VK_ATTACHMENT_STORE_OP_STORE;attachment.stencilLoadOp=VK_ATTACHMENT_LOAD_OP_DONT_CARE;attachment.stencilStoreOp=VK_ATTACHMENT_STORE_OP_DONT_CARE;attachment.initialLayout=VK_IMAGE_LAYOUT_UNDEFINED;attachment.finalLayout=VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
        VkAttachmentReference color{0,VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};VkSubpassDescription sub{};sub.pipelineBindPoint=VK_PIPELINE_BIND_POINT_GRAPHICS;sub.colorAttachmentCount=1;sub.pColorAttachments=&color;
        VkSubpassDependency dependency{};dependency.srcSubpass=VK_SUBPASS_EXTERNAL;dependency.dstSubpass=0;dependency.srcStageMask=VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;dependency.dstStageMask=VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;dependency.dstAccessMask=VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        VkRenderPassCreateInfo rc{};rc.sType=VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;rc.attachmentCount=1;rc.pAttachments=&attachment;rc.subpassCount=1;rc.pSubpasses=&sub;rc.dependencyCount=1;rc.pDependencies=&dependency;VK_OK(vkCreateRenderPass(device,&rc,nullptr,&pass));
        VkSemaphoreCreateInfo sem{};sem.sType=VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        for(uint32_t i=0;i<count;i++){
            VkImageViewCreateInfo view{};view.sType=VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;view.image=images[i];view.viewType=VK_IMAGE_VIEW_TYPE_2D;view.format=format;view.subresourceRange.aspectMask=VK_IMAGE_ASPECT_COLOR_BIT;view.subresourceRange.levelCount=1;view.subresourceRange.layerCount=1;VK_OK(vkCreateImageView(device,&view,nullptr,&views[i]));
            VkFramebufferCreateInfo fb{};fb.sType=VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;fb.renderPass=pass;fb.attachmentCount=1;fb.pAttachments=&views[i];fb.width=extent.width;fb.height=extent.height;fb.layers=1;VK_OK(vkCreateFramebuffer(device,&fb,nullptr,&targets[i]));VK_OK(vkCreateSemaphore(device,&sem,nullptr,&finished[i]));
        }
        return true;
    }
    void rect(VkCommandBuffer command,const float color[4],int x,int y,int width,int height){
        int right=minimum(x+width,(int)extent.width),bottom=minimum(y+height,(int)extent.height);x=maximum(x,0);y=maximum(y,0);if(right<=x||bottom<=y)return;
        VkClearAttachment attachment{};attachment.aspectMask=VK_IMAGE_ASPECT_COLOR_BIT;memcpy(attachment.clearValue.color.float32,color,4*sizeof(float));VkClearRect area{};area.rect.offset={x,y};area.rect.extent={(uint32_t)(right-x),(uint32_t)(bottom-y)};area.layerCount=1;vkCmdClearAttachments(command,1,&attachment,1,&area);
    }
    bool draw(){
        if(!device||!swapchain)return false;
        VK_OK(vkWaitForFences(device,1,&fences[slot],VK_TRUE,1000000000ULL));uint32_t image=0;VkResult acquired=vkAcquireNextImageKHR(device,swapchain,1000000000ULL,available[slot],VK_NULL_HANDLE,&image);if(acquired==VK_ERROR_OUT_OF_DATE_KHR)return resize();if(acquired!=VK_SUCCESS&&acquired!=VK_SUBOPTIMAL_KHR)return fail("vkAcquireNextImageKHR",acquired);
        VK_OK(vkResetFences(device,1,&fences[slot]));VkCommandBuffer command=commands[slot];VK_OK(vkResetCommandBuffer(command,0));VkCommandBufferBeginInfo begin{};begin.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;VK_OK(vkBeginCommandBuffer(command,&begin));
        VkClearValue background{};background.color.float32[0]=.018f;background.color.float32[1]=.025f;background.color.float32[2]=.045f;background.color.float32[3]=1.f;
        VkRenderPassBeginInfo render{};render.sType=VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;render.renderPass=pass;render.framebuffer=targets[image];render.renderArea.extent=extent;render.clearValueCount=1;render.pClearValues=&background;vkCmdBeginRenderPass(command,&render,VK_SUBPASS_CONTENTS_INLINE);
        SnakeState snapshot;{Lock lock(&game_mutex);snapshot=game;}cell=maximum(2,minimum((int)extent.width-32,(int)extent.height-32)/SNAKE_COLS);board_x=((int)extent.width-cell*SNAKE_COLS)/2;board_y=((int)extent.height-cell*SNAKE_ROWS)/2;
        const float board[]={.045f,.065f,.10f,1},grid[]={.09f,.125f,.17f,1},white[]={1,.83f,.7f,1},food[]={1,.12f,.22f,1},eyes[]={.015f,.02f,.03f,1};rect(command,board,board_x,board_y,cell*SNAKE_COLS,cell*SNAKE_ROWS);
        if(snapshot.grid)for(int i=0;i<=SNAKE_COLS;i++){rect(command,grid,board_x+i*cell,board_y,1,cell*SNAKE_ROWS);rect(command,grid,board_x,board_y+i*cell,cell*SNAKE_COLS,1);}
        int inset=maximum(1,cell/9);if(snapshot.food_x>=0){rect(command,white,board_x+snapshot.food_x*cell+inset,board_y+snapshot.food_y*cell+inset,cell-inset*2,cell-inset*2);rect(command,food,board_x+snapshot.food_x*cell+inset*2,board_y+snapshot.food_y*cell+inset*2,cell-inset*4,cell-inset*4);}
        for(int i=snapshot.length-1;i>=0;i--){float color[4];snake_color(i,color);rect(command,color,board_x+snapshot.x[i]*cell+inset,board_y+snapshot.y[i]*cell+inset,cell-inset*2,cell-inset*2);}
        if(snapshot.length){int x=board_x+snapshot.x[0]*cell,y=board_y+snapshot.y[0]*cell,size=maximum(1,cell/8);if(snapshot.direction==0||snapshot.direction==2){int ey=y+(snapshot.direction==0?cell/4:cell*3/4);rect(command,eyes,x+cell/4,ey,size,size);rect(command,eyes,x+cell*3/4-size,ey,size,size);}else{int ex=x+(snapshot.direction==3?cell/4:cell*3/4);rect(command,eyes,ex,y+cell/4,size,size);rect(command,eyes,ex,y+cell*3/4-size,size,size);}}
        vkCmdEndRenderPass(command);VK_OK(vkEndCommandBuffer(command));VkPipelineStageFlags wait=VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;VkSubmitInfo submit{};submit.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO;submit.waitSemaphoreCount=1;submit.pWaitSemaphores=&available[slot];submit.pWaitDstStageMask=&wait;submit.commandBufferCount=1;submit.pCommandBuffers=&command;submit.signalSemaphoreCount=1;submit.pSignalSemaphores=&finished[image];VK_OK(vkQueueSubmit(queue,1,&submit,fences[slot]));
        VkPresentInfoKHR present{};present.sType=VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;present.waitSemaphoreCount=1;present.pWaitSemaphores=&finished[image];present.swapchainCount=1;present.pSwapchains=&swapchain;present.pImageIndices=&image;VkResult result=vkQueuePresentKHR(queue,&present);slot=(slot+1)%2;if(result==VK_ERROR_OUT_OF_DATE_KHR||result==VK_SUBOPTIMAL_KHR)return resize();if(result!=VK_SUCCESS)return fail("vkQueuePresentKHR",result);frames++;return true;
    }
    void close(){
        if(device){vkDeviceWaitIdle(device);clear_swap();for(int i=0;i<2;i++){if(available[i])vkDestroySemaphore(device,available[i],nullptr);available[i]=VK_NULL_HANDLE;if(fences[i])vkDestroyFence(device,fences[i],nullptr);fences[i]=VK_NULL_HANDLE;}if(pool)vkDestroyCommandPool(device,pool,nullptr);pool=VK_NULL_HANDLE;vkDestroyDevice(device,nullptr);device=VK_NULL_HANDLE;}
        if(surface&&instance)vkDestroySurfaceKHR(instance,surface,nullptr);surface=VK_NULL_HANDLE;if(instance)vkDestroyInstance(instance,nullptr);instance=VK_NULL_HANDLE;physical=VK_NULL_HANDLE;if(window)ANativeWindow_release(window);window=nullptr;
    }
};
static Renderer renderer;
extern "C" JNIEXPORT void JNICALL Java_com_termux_examples_vulkansnake_GameNative_reset(JNIEnv*,jclass,jint seed,jboolean wrap,jboolean grid){Lock lock(&game_mutex);snake_reset(&game,(uint32_t)seed,wrap,grid);}
extern "C" JNIEXPORT void JNICALL Java_com_termux_examples_vulkansnake_GameNative_turn(JNIEnv*,jclass,jint direction){Lock lock(&game_mutex);snake_turn(&game,direction);}
extern "C" JNIEXPORT jint JNICALL Java_com_termux_examples_vulkansnake_GameNative_step(JNIEnv*,jclass){Lock lock(&game_mutex);return snake_step(&game);}
extern "C" JNIEXPORT void JNICALL Java_com_termux_examples_vulkansnake_GameNative_options(JNIEnv*,jclass,jboolean wrap,jboolean grid){Lock lock(&game_mutex);game.wrap=wrap;game.grid=grid;}
extern "C" JNIEXPORT jintArray JNICALL Java_com_termux_examples_vulkansnake_GameNative_state(JNIEnv *env,jclass){int values[SNAKE_HEADER+SNAKE_MAX*2],n;{Lock lock(&game_mutex);n=snake_encode(&game,values);}jintArray output=env->NewIntArray(n);if(output)env->SetIntArrayRegion(output,0,n,values);return output;}
extern "C" JNIEXPORT jboolean JNICALL Java_com_termux_examples_vulkansnake_GameNative_restore(JNIEnv *env,jclass,jintArray values){int n=values?env->GetArrayLength(values):0;if(n<SNAKE_HEADER||n>SNAKE_HEADER+SNAKE_MAX*2)return JNI_FALSE;int input[SNAKE_HEADER+SNAKE_MAX*2];env->GetIntArrayRegion(values,0,n,input);Lock lock(&game_mutex);return snake_restore(&game,input,n)?JNI_TRUE:JNI_FALSE;}
extern "C" JNIEXPORT jboolean JNICALL Java_com_termux_examples_vulkansnake_GameNative_open(JNIEnv *env,jclass,jobject surface){Lock lock(&render_mutex);return renderer.init(env,surface)?JNI_TRUE:JNI_FALSE;}
extern "C" JNIEXPORT jboolean JNICALL Java_com_termux_examples_vulkansnake_GameNative_render(JNIEnv*,jclass){Lock lock(&render_mutex);return renderer.draw()?JNI_TRUE:JNI_FALSE;}
extern "C" JNIEXPORT void JNICALL Java_com_termux_examples_vulkansnake_GameNative_close(JNIEnv*,jclass){Lock lock(&render_mutex);renderer.close();}
extern "C" JNIEXPORT jstring JNICALL Java_com_termux_examples_vulkansnake_GameNative_info(JNIEnv *env,jclass){
    SnakeState snapshot;{Lock lock(&game_mutex);snapshot=game;}Lock lock(&render_mutex);char text[1600],driver[256],error[256];snprintf(driver,sizeof(driver),"%s",renderer.driver);snprintf(error,sizeof(error),"%s",renderer.error);for(char *p=driver;*p;p++)if(*p=='"'||*p=='\\'||(unsigned char)*p<32)*p='?';for(char *p=error;*p;p++)if(*p=='"'||*p=='\\'||(unsigned char)*p<32)*p='?';
    uint32_t colors[SNAKE_MAX];int unique=0;for(int i=0;i<snapshot.length;i++){float c[4];snake_color(i,c);uint32_t packed=((uint32_t)(c[0]*255)<<16)|((uint32_t)(c[1]*255)<<8)|(uint32_t)(c[2]*255);bool found=false;for(int j=0;j<unique;j++)if(colors[j]==packed)found=true;if(!found)colors[unique++]=packed;}
    snprintf(text,sizeof(text),"{\"backend\":\"Vulkan\",\"buildHost\":\"%s\",\"device\":\"%s\",\"api\":%u,\"frames\":%llu,\"generation\":%d,\"width\":%u,\"height\":%u,\"boardX\":%d,\"boardY\":%d,\"cell\":%d,\"segments\":%d,\"distinctColors\":%d,\"score\":%d,\"alive\":%s,\"error\":\"%s\"}",SNAKE_BUILD_HOST,driver,renderer.api,(unsigned long long)renderer.frames,renderer.generation,renderer.extent.width,renderer.extent.height,renderer.board_x,renderer.board_y,renderer.cell,snapshot.length,unique,snapshot.score,snapshot.alive?"true":"false",error);return env->NewStringUTF(text);
}
