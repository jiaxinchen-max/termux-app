/* Executes the real renderer decoder, using a Vulkan implementation (Lavapipe
 * on the host, the vendor driver on Android). No duplicated decode algorithm. */
#include <assert.h>
#include <fcntl.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "../../../src/main/cpp/third_party/vortek/vortekrenderer/src/texture_decoder.c"

VulkanWrapper vulkanWrapper;
#define CHECK(expr) do { VkResult result_=(expr); if(result_!=VK_SUCCESS){fprintf(stderr,"FAIL %s:%d %s result=%d\n",__FILE__,__LINE__,#expr,result_);abort();} } while(0)
static uint32_t seed=0x2468abcd;
static uint32_t randomWord(void) { seed^=seed<<13;seed^=seed>>17;seed^=seed<<5;return seed; }
static unsigned tests;
#include "state_upload_test.h"

static void runUpload(TextureDecoder* d, VkQueue queue, VkCommandPool pool, VkFormat format,
                      uint32_t width, uint32_t height, bool cpu, uint32_t rowLength, uint32_t layers, uint32_t depth, GraphicsProbe* probe) {
    bool secondary=cpu && format==VK_FORMAT_BC7_SRGB_BLOCK;
    const size_t sourceOffset=16;
    VkBufferImageCopy region={.bufferOffset=sourceOffset,.bufferRowLength=rowLength,.bufferImageHeight=rowLength ? ((height+3)/4*4+12) : 0,
        .imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,1,depth>1?0:1,layers},.imageOffset={4,4,depth>1?1:0},.imageExtent={width,height,depth}};
    size_t srcSize,outSize;assert(BCFormat_layout(format,&region,&srcSize,&outSize));
    TextureDecoder_Buffer source={0},readback={0},encoded={0},copiedBlocks={0};
    CHECK(createBuffer(d,&source,srcSize+sourceOffset,VK_BUFFER_USAGE_TRANSFER_SRC_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT|(cpu?0:VK_BUFFER_USAGE_STORAGE_BUFFER_BIT),cpu));
    CHECK(createBuffer(d,&readback,outSize,VK_BUFFER_USAGE_TRANSFER_DST_BIT,true));
    CHECK(createBuffer(d,&encoded,srcSize+32,VK_BUFFER_USAGE_TRANSFER_DST_BIT,true));
    CHECK(createBuffer(d,&copiedBlocks,srcSize+32,VK_BUFFER_USAGE_TRANSFER_DST_BIT,true));
    memset(encoded.mapping,0x5a,srcSize+32);memset(copiedBlocks.mapping,0x5a,srcSize+32);
    uint8_t* data=cpu ? (uint8_t*)source.mapping+sourceOffset : malloc(srcSize);
    assert(data);
    for(size_t i=0;i<srcSize;i++)data[i]=randomWord();
    /* Include every BC7 mode/BC6 mode across the deterministic random corpus. */
    if(format>=VK_FORMAT_BC7_UNORM_BLOCK) for(size_t i=0;i<srcSize;i+=16)data[i]=(data[i]&0x80)|(1u<<((i/16)%8));
    char path[]="/tmp/vortek-bc-test-XXXXXX";
#ifdef __ANDROID__
    strcpy(path,"/data/local/tmp/bc-XXXXXX");
#endif
    int fd=-1;
    if(cpu) {
        fd=mkstemp(path);
        if(fd<0){perror("mkstemp");abort();}
        unlink(path);assert(ftruncate(fd,srcSize+sourceOffset)==0);
    }
    /* CPU source mapping is deliberately populated AFTER command recording. */
    ResourceMemory memory={.fd=fd,.allocationSize=srcSize+sourceOffset};
    TextureDecoder_addBoundBuffer(d,&memory,source.buffer,0);
    TextureDecoder_bufferUsage(d,source.buffer,cpu?0:VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
    if(!cpu) {
        TextureDecoder_BoundBuffer* bound=SparseArray64_get(&d->boundBuffers,(int64_t)source.buffer);
        assert(bound && bound->fd<0 && !source.mapping);
    }
    VkImageCreateInfo ci={.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,.imageType=depth>1?VK_IMAGE_TYPE_3D:VK_IMAGE_TYPE_2D,.format=format,
        .extent={(width+4)*2,(height+4)*2,depth>1?(depth+1)*2:1},.mipLevels=2,.arrayLayers=depth>1?1:layers+1,.samples=VK_SAMPLE_COUNT_1_BIT,.tiling=VK_IMAGE_TILING_OPTIMAL,
        .usage=VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT};
    VkImage image;CHECK(TextureDecoder_createImage(d,&ci,&image));
    VkMemoryRequirements req;vulkanWrapper.vkGetImageMemoryRequirements(d->device,image,&req);
    uint32_t type=0;while(!(req.memoryTypeBits&(1u<<type)))type++;
    VkMemoryAllocateInfo ai={.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.allocationSize=req.size,.memoryTypeIndex=type};
    VkDeviceMemory imageMemory;CHECK(vulkanWrapper.vkAllocateMemory(d->device,&ai,NULL,&imageMemory));
    CHECK(vulkanWrapper.vkBindImageMemory(d->device,image,imageMemory,0));
    VkImageCreateInfo copyCI=ci;copyCI.extent=(VkExtent3D){width,height,depth};copyCI.mipLevels=1;copyCI.arrayLayers=layers;
    VkImage copied;CHECK(TextureDecoder_createImage(d,&copyCI,&copied));
    VkMemoryRequirements copiedReq;vulkanWrapper.vkGetImageMemoryRequirements(d->device,copied,&copiedReq);
    uint32_t copiedType=0;while(!(copiedReq.memoryTypeBits&(1u<<copiedType)))copiedType++;
    VkMemoryAllocateInfo copiedAI={.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.allocationSize=copiedReq.size,.memoryTypeIndex=copiedType};
    VkDeviceMemory copiedMemory;CHECK(vulkanWrapper.vkAllocateMemory(d->device,&copiedAI,NULL,&copiedMemory));
    CHECK(vulkanWrapper.vkBindImageMemory(d->device,copied,copiedMemory,0));
    VkCommandBufferAllocateInfo cai={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,.level=secondary?VK_COMMAND_BUFFER_LEVEL_SECONDARY:VK_COMMAND_BUFFER_LEVEL_PRIMARY,.commandBufferCount=1};
    VkCommandBuffer cb;CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&cai,&cb));TextureDecoder_addCommand(d,cb,&cai);
    VkCommandBufferInheritanceInfo inheritance={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_INHERITANCE_INFO};
    VkCommandBufferBeginInfo bi={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,.pInheritanceInfo=secondary?&inheritance:NULL};
    CHECK(vulkanWrapper.vkBeginCommandBuffer(cb,&bi));TextureDecoder_beginCommand(d,cb,bi.flags);
    if(cpu && layers==1 && depth==1)TextureDecoder_computeStateUsed(d,cb,TEXTURE_DECODER_COMPUTE_PIPELINE);
    VkImageMemoryBarrier barrier={.sType=VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,.oldLayout=VK_IMAGE_LAYOUT_UNDEFINED,.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
        .dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,.srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,
        .image=image,.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,1,1,depth>1?0:1,layers}};
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,NULL,0,NULL,1,&barrier);
    if(!cpu) {
        vulkanWrapper.vkCmdUpdateBuffer(cb,source.buffer,sourceOffset,srcSize,data);
        TextureDecoder_gpuWriteBuffer(d,cb,source.buffer);
        VkMemoryBarrier srcBarrier={.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER,.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT};
        vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,1,&srcBarrier,0,NULL,0,NULL);
    }
    if(probe)probeBeforeUpload(d,cb,probe);
    TextureDecoder_copyBufferToImage(d,cb,source.buffer,image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&region);
    CHECK(TextureDecoder_commandResult(d,cb));
    if(probe)probeAfterUpload(d,cb,probe);
    TextureDecoder_Command* c=command(d,cb);assert(c&&c->jobs);assert(c->jobs->gpu==!cpu);
    barrier.oldLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;barrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    barrier.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;barrier.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,NULL,0,NULL,1,&barrier);
    VkBufferImageCopy copy=region;copy.bufferOffset=0;copy.bufferRowLength=copy.bufferImageHeight=0;
    VkBufferImageCopy encodedRegion=region;encodedRegion.bufferOffset=16;
    if(format%2)TextureDecoder_copyImageToBuffer(d,cb,image,encoded.buffer,1,&encodedRegion);
    else {
        VkBufferImageCopy2 r2={.sType=VK_STRUCTURE_TYPE_BUFFER_IMAGE_COPY_2,.bufferOffset=16,
            .bufferRowLength=region.bufferRowLength,.bufferImageHeight=region.bufferImageHeight,
            .imageSubresource=region.imageSubresource,.imageOffset=region.imageOffset,.imageExtent=region.imageExtent};
        VkCopyImageToBufferInfo2 info={.sType=VK_STRUCTURE_TYPE_COPY_IMAGE_TO_BUFFER_INFO_2,.srcImage=image,
            .srcImageLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,.dstBuffer=encoded.buffer,.regionCount=1,.pRegions=&r2};
        TextureDecoder_copyImageToBuffer2(d,cb,&info);
    }
    VkImageMemoryBarrier copiedBarrier=barrier;copiedBarrier.image=copied;
    copiedBarrier.oldLayout=VK_IMAGE_LAYOUT_UNDEFINED;copiedBarrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    copiedBarrier.srcAccessMask=0;copiedBarrier.dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
    copiedBarrier.subresourceRange=(VkImageSubresourceRange){VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,layers};
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,NULL,0,NULL,1,&copiedBarrier);
    VkImageCopy imageCopy={.srcSubresource=region.imageSubresource,.srcOffset=region.imageOffset,
        .dstSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,layers},.extent=region.imageExtent};
    if(format%2)TextureDecoder_copyImage(d,cb,image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,copied,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&imageCopy);
    else {
        VkImageCopy2 r2={.sType=VK_STRUCTURE_TYPE_IMAGE_COPY_2,.srcSubresource=imageCopy.srcSubresource,.srcOffset=imageCopy.srcOffset,
            .dstSubresource=imageCopy.dstSubresource,.dstOffset=imageCopy.dstOffset,.extent=imageCopy.extent};
        VkCopyImageInfo2 info={.sType=VK_STRUCTURE_TYPE_COPY_IMAGE_INFO_2,.srcImage=image,.srcImageLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
            .dstImage=copied,.dstImageLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,.regionCount=1,.pRegions=&r2};
        TextureDecoder_copyImage2(d,cb,&info);
    }
    CHECK(TextureDecoder_commandResult(d,cb));
    copiedBarrier.oldLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;copiedBarrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    copiedBarrier.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;copiedBarrier.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,NULL,0,NULL,1,&copiedBarrier);
    VkBufferImageCopy copiedRegion=encodedRegion;copiedRegion.imageSubresource=imageCopy.dstSubresource;copiedRegion.imageOffset=(VkOffset3D){0};
    TextureDecoder_copyImageToBuffer(d,cb,copied,copiedBlocks.buffer,1,&copiedRegion);
    /* Compare decoded pixels from the destination too, independently of shadow. */
    copy.imageSubresource=imageCopy.dstSubresource;copy.imageOffset=(VkOffset3D){0};
    vulkanWrapper.vkCmdCopyImageToBuffer(cb,copied,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,readback.buffer,1,&copy);
    VkMemoryBarrier host={.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER,.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,.dstAccessMask=VK_ACCESS_HOST_READ_BIT};
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,1,&host,0,NULL,0,NULL);
    CHECK(vulkanWrapper.vkEndCommandBuffer(cb));
    if(cpu)assert(pwrite(fd,data,srcSize,sourceOffset)==srcSize);
    uint8_t* expected=malloc(outSize);assert(BCCodec_decode(format,&region,data,srcSize,expected,outSize));
    VkCommandBuffer submitted=cb;
    if(secondary) {
        VkCommandBufferAllocateInfo primaryAI=cai;primaryAI.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&primaryAI,&submitted));TextureDecoder_addCommand(d,submitted,&primaryAI);
        VkCommandBufferBeginInfo begin={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        CHECK(vulkanWrapper.vkBeginCommandBuffer(submitted,&begin));
        vulkanWrapper.vkCmdExecuteCommands(submitted,1,&cb);TextureDecoder_executeCommands(d,submitted,1,&cb);
        CHECK(vulkanWrapper.vkEndCommandBuffer(submitted));
    }
    VkSubmitInfo si={.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO,.commandBufferCount=1,.pCommandBuffers=&submitted};
    for(int iteration=0;iteration<2;iteration++) {
        if(iteration && cpu){data[0]^=0x38;assert(pwrite(fd,data,srcSize,sourceOffset)==srcSize);assert(BCCodec_decode(format,&region,data,srcSize,expected,outSize));}
        CHECK(TextureDecoder_prepareSubmit(d,1,&si));CHECK(vulkanWrapper.vkQueueSubmit(queue,1,&si,VK_NULL_HANDLE));CHECK(vulkanWrapper.vkQueueWaitIdle(queue));
        uint8_t* expectedBlocks=malloc(srcSize+32);memset(expectedBlocks,0x5a,srcSize+32);
        BCFormat fmt;assert(BCFormat_get(format,&fmt));
        size_t row=((size_t)(rowLength?rowLength:width)+3)/4*fmt.blockBytes;
        size_t imageHeight=((size_t)(rowLength?region.bufferImageHeight:height)+3)/4;
        for(size_t slice=0;slice<(size_t)layers*depth;slice++)for(size_t y=0;y<(height+3)/4;y++) {
            size_t offset=(slice*imageHeight+y)*row;
            memcpy(expectedBlocks+16+offset,data+offset,((size_t)width+3)/4*fmt.blockBytes);
        }
        assert(!memcmp(encoded.mapping,expectedBlocks,srcSize+32));
        assert(!memcmp(copiedBlocks.mapping,expectedBlocks,srcSize+32));
        free(expectedBlocks);
        if(probe)probeVerify(probe);
        uint8_t* actual=readback.mapping;
        for(size_t i=0;i<outSize;i++)if(actual[i]!=expected[i]) {
            fprintf(stderr,"DECODE MISMATCH fmt=%d cpu=%d %ux%u row=%u layers=%u byte=%zu actual=%u expected=%u\n",format,cpu,width,height,rowLength,layers,i,actual[i],expected[i]);abort();
        }
    }
    free(expected);
    if(secondary){vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&submitted);TextureDecoder_resetCommand(d,submitted,true);}
    vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&cb);TextureDecoder_resetCommand(d,cb,true);
    TextureDecoder_destroyImage(d,copied);vulkanWrapper.vkFreeMemory(d->device,copiedMemory,NULL);
    destroyBuffer(d,&encoded);destroyBuffer(d,&copiedBlocks);
    TextureDecoder_destroyImage(d,image);vulkanWrapper.vkFreeMemory(d->device,imageMemory,NULL);
    TextureDecoder_removeBoundBuffer(d,source.buffer);TextureDecoder_bufferUsage(d,source.buffer,0);if(fd>=0)close(fd);if(!cpu)free(data);destroyBuffer(d,&source);destroyBuffer(d,&readback);
    tests++;
}

static void runStateUploads(TextureDecoder* d, VkQueue queue, VkCommandPool pool) {
    d->context->textureDecoder=d;
    VkCommandBufferAllocateInfo ai={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,
        .level=VK_COMMAND_BUFFER_LEVEL_SECONDARY,.commandBufferCount=1};
    VkCommandBuffer secondary;CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&ai,&secondary));TextureDecoder_addCommand(d,secondary,&ai);
    VkCommandBufferInheritanceInfo inheritance={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_INHERITANCE_INFO};
    VkCommandBufferBeginInfo bi={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,.pInheritanceInfo=&inheritance};
    CHECK(vulkanWrapper.vkBeginCommandBuffer(secondary,&bi));TextureDecoder_beginCommand(d,secondary,0);
    CHECK(vulkanWrapper.vkEndCommandBuffer(secondary));
    VkShaderStageFlags stages[]={VK_SHADER_STAGE_VERTEX_BIT,VK_SHADER_STAGE_FRAGMENT_BIT,VK_SHADER_STAGE_ALL_GRAPHICS};
    VkFormat formats[]={VK_FORMAT_BC3_UNORM_BLOCK,VK_FORMAT_BC3_SRGB_BLOCK,VK_FORMAT_BC7_UNORM_BLOCK};
    for(int stage=0;stage<3;stage++) {
        GraphicsProbe p={.stages=stages[stage]};createProbe(d,&p);
        {
            VkCommandBufferAllocateInfo smokeAI=ai;smokeAI.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;
            VkCommandBuffer smoke;CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&smokeAI,&smoke));TextureDecoder_addCommand(d,smoke,&smokeAI);
            VkCommandBufferBeginInfo begin={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
            CHECK(vulkanWrapper.vkBeginCommandBuffer(smoke,&begin));TextureDecoder_beginCommand(d,smoke,0);
            probeBeforeUpload(d,smoke,&p);probeAfterUpload(d,smoke,&p);
            CHECK(vulkanWrapper.vkEndCommandBuffer(smoke));
            VkSubmitInfo submit={.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO,.commandBufferCount=1,.pCommandBuffers=&smoke};
            CHECK(vulkanWrapper.vkQueueSubmit(queue,1,&submit,VK_NULL_HANDLE));CHECK(vulkanWrapper.vkQueueWaitIdle(queue));
            probeVerify(&p);tests++;TextureDecoder_resetCommand(d,smoke,true);vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&smoke);
        }
        for(int afterSecondary=0;afterSecondary<2;afterSecondary++) {
            p.secondary=afterSecondary?secondary:VK_NULL_HANDLE;
            for(int fmt=0;fmt<3;fmt++)runUpload(d,queue,pool,formats[fmt],7,5,false,12,1,1,&p);
        }
        if(stage==0)runComputeGuards(d,pool,&p);
        destroyProbe(d,&p);
    }
    TextureDecoder_resetCommand(d,secondary,true);vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&secondary);
    vt_free(&d->context->memoryPool);
    d->context->textureDecoder=NULL;
}

static VKAPI_ATTR VkResult VKAPI_CALL failMap(VkDevice device,VkDeviceMemory memory,VkDeviceSize offset,VkDeviceSize size,VkMemoryMapFlags flags,void** data) {
    (void)device;(void)memory;(void)offset;(void)size;(void)flags;*data=NULL;return VK_ERROR_MEMORY_MAP_FAILED;
}

static void runRecordingFailures(TextureDecoder* d,VkCommandPool pool) {
    VkImageCreateInfo ci={.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,.imageType=VK_IMAGE_TYPE_2D,
        .format=VK_FORMAT_BC1_RGBA_UNORM_BLOCK,.extent={8,8,1},.mipLevels=1,.arrayLayers=1,
        .samples=VK_SAMPLE_COUNT_1_BIT,.tiling=VK_IMAGE_TILING_OPTIMAL,.usage=VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT};
    VkImage image;CHECK(TextureDecoder_createImage(d,&ci,&image));
    TextureDecoder_Buffer source={0};CHECK(createBuffer(d,&source,256,VK_BUFFER_USAGE_TRANSFER_SRC_BIT,false));
    ResourceMemory memory={.fd=-1,.allocationSize=256};TextureDecoder_addBoundBuffer(d,&memory,source.buffer,0);
    VkCommandBufferAllocateInfo ai={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY,.commandBufferCount=1};
    VkCommandBuffer cb;CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&ai,&cb));TextureDecoder_addCommand(d,cb,&ai);
    VkBufferImageCopy region={.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},.imageExtent={8,8,1}};
    PFN_vkMapMemory map=vulkanWrapper.vkMapMemory;
    int fd=open("/dev/zero",O_RDONLY);assert(fd>=0);
    VkQueueFlags queueFlags=command(d,cb)->queueFlags;
    for(int scenario=0;scenario<6;scenario++) {
        CHECK(vulkanWrapper.vkResetCommandBuffer(cb,0));
        VkCommandBufferBeginInfo bi={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,.flags=scenario==5?0:VK_COMMAND_BUFFER_USAGE_SIMULTANEOUS_USE_BIT};
        CHECK(vulkanWrapper.vkBeginCommandBuffer(cb,&bi));TextureDecoder_beginCommand(d,cb,bi.flags);
        TextureDecoder_Command* c=command(d,cb);c->queueFlags=queueFlags;
        if(scenario==0)vulkanWrapper.vkMapMemory=failMap; /* output-buffer-map */
        if(scenario==2)TextureDecoder_removeBoundBuffer(d,source.buffer); /* source-binding-missing */
        if(scenario==3) {
            memory.fd=fd;memory.allocationSize=4;TextureDecoder_addBoundBuffer(d,&memory,source.buffer,0);
        }
        if(scenario==4) {
            memory.fd=-1;memory.allocationSize=256;TextureDecoder_addBoundBuffer(d,&memory,source.buffer,0);
            c->simultaneous=false;c->queueFlags=VK_QUEUE_TRANSFER_BIT; /* must not dispatch compute */
        }
        if(scenario==5)vulkanWrapper.vkMapMemory=failMap; /* private GPU parameter buffer map failure */
        TextureDecoder_copyBufferToImage(d,cb,source.buffer,image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&region);
        assert(TextureDecoder_commandResult(d,cb)==VK_ERROR_MEMORY_MAP_FAILED && !c->jobs);
        vulkanWrapper.vkMapMemory=map;CHECK(vulkanWrapper.vkEndCommandBuffer(cb));tests++;
    }
    close(fd);TextureDecoder_resetCommand(d,cb,true);vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&cb);
    TextureDecoder_removeBoundBuffer(d,source.buffer);destroyBuffer(d,&source);TextureDecoder_destroyImage(d,image);
}

static PFN_vkAllocateMemory originalAllocate;
static VKAPI_ATTR VkResult VKAPI_CALL failAllocate(VkDevice device,const VkMemoryAllocateInfo* info,const VkAllocationCallbacks* callbacks,VkDeviceMemory* memory) {
    (void)device;(void)info;(void)callbacks;*memory=VK_NULL_HANDLE;return VK_ERROR_OUT_OF_DEVICE_MEMORY;
}

static void runLifetimeFailures(TextureDecoder* d, VkCommandPool pool) {
    TextureDecoder_Buffer buffer={0};
    originalAllocate=vulkanWrapper.vkAllocateMemory;vulkanWrapper.vkAllocateMemory=failAllocate;
    assert(createBuffer(d,&buffer,256,VK_BUFFER_USAGE_TRANSFER_SRC_BIT,true)==VK_ERROR_OUT_OF_DEVICE_MEMORY);
    assert(!buffer.buffer && !buffer.memory && !buffer.mapping);
    VkImageCreateInfo ci={.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,.imageType=VK_IMAGE_TYPE_2D,
        .format=VK_FORMAT_BC7_UNORM_BLOCK,.extent={4,4,1},.mipLevels=1,.arrayLayers=1,
        .samples=VK_SAMPLE_COUNT_1_BIT,.tiling=VK_IMAGE_TILING_OPTIMAL,.usage=VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT};
    VkImage image;
    int tracked=d->images.size;
    assert(TextureDecoder_createImage(d,&ci,&image)==VK_ERROR_OUT_OF_DEVICE_MEMORY);
    assert(!image && d->images.size==tracked); /* shadow allocation unwinds native image */
    vulkanWrapper.vkAllocateMemory=originalAllocate;
    VkCommandBufferAllocateInfo ai={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY,.commandBufferCount=1};
    VkCommandBuffer cb;CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&ai,&cb));TextureDecoder_addCommand(d,cb,&ai);
    TextureDecoder_Command* c=command(d,cb);assert(c);
    TextureDecoder_computeStateUsed(d,cb,TEXTURE_DECODER_COMPUTE_PIPELINE);assert(c->computeStateUsed);
    TextureDecoder_beginCommand(d,cb,VK_COMMAND_BUFFER_USAGE_SIMULTANEOUS_USE_BIT);assert(!c->computeStateUsed && c->simultaneous);
    TextureDecoder_gpuWriteBuffer(d,cb,(VkBuffer)0x1234);assert(gpuWritten(d,cb,(VkBuffer)0x1234,0));
    TextureDecoder_Job* job=calloc(1,sizeof(*job));job->fd=-1;job->source=(VkBuffer)0x1234;c->jobs=job;
    assert(prepareCommand(d,cb,0)==VK_ERROR_FEATURE_NOT_PRESENT);
    TextureDecoder_resetCommand(d,cb,false);assert(!c->jobs && !c->gpuWrites.size && !c->error);
    job=calloc(1,sizeof(*job));job->fd=-1;job->source=(VkBuffer)0x5678;job->allocationSize=16;c->jobs=job;
    assert(prepareCommand(d,cb,0)==VK_ERROR_MEMORY_MAP_FAILED);
    TextureDecoder_resetPool(d,pool,false);assert(!c->jobs && !c->error);
    /* FD zero is valid, and bindings/jobs own duplicates, not a ResourceMemory pointer. */
    int saved=dup(0);close(0);
    int fd=open("/dev/zero",O_RDONLY);assert(fd==0);
    ResourceMemory memory={.fd=fd,.allocationSize=16};
    TextureDecoder_addBoundBuffer(d,&memory,(VkBuffer)0x7777,0);
    TextureDecoder_BoundBuffer* b=SparseArray64_get(&d->boundBuffers,0x7777);assert(b && b->fd>=0);
    close(fd);TextureDecoder_removeBoundBuffer(d,(VkBuffer)0x7777);
    if(saved>=0){assert(dup2(saved,0)==0);close(saved);}
    TextureDecoder_resetCommand(d,cb,true);vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&cb);
    VkFormatProperties p={.optimalTilingFeatures=VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT};
    TextureDecoder_formatProperties(d->physicalDevice,VK_FORMAT_ETC2_R8G8B8_UNORM_BLOCK,&p);
    assert(p.optimalTilingFeatures==VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT); /* no fabricated ETC emulation */
    VkImageFormatProperties ip;
    assert(getCompressedImageFormatProperties(d->physicalDevice,VK_FORMAT_BC7_UNORM_BLOCK,VK_IMAGE_TYPE_2D,VK_IMAGE_TILING_OPTIMAL,
        VK_IMAGE_USAGE_STORAGE_BIT,0,&ip)==VK_ERROR_FORMAT_NOT_SUPPORTED);
    VkFormat formats[]={VK_FORMAT_BC7_UNORM_BLOCK,VK_FORMAT_BC7_SRGB_BLOCK};
    VkImageFormatListCreateInfo list={.sType=VK_STRUCTURE_TYPE_IMAGE_FORMAT_LIST_CREATE_INFO,.viewFormatCount=2,.pViewFormats=formats};
    VkPhysicalDeviceImageFormatInfo2 info={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2,.pNext=&list,
        .format=VK_FORMAT_BC7_UNORM_BLOCK,.type=VK_IMAGE_TYPE_2D,.tiling=VK_IMAGE_TILING_OPTIMAL,
        .usage=VK_IMAGE_USAGE_SAMPLED_BIT,.flags=VK_IMAGE_CREATE_MUTABLE_FORMAT_BIT};
    VkImageFormatProperties2 props={.sType=VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2};
    CHECK(getCompressedImageFormatProperties2(d->physicalDevice,&info,&props));
    assert(list.pViewFormats==formats && formats[0]==VK_FORMAT_BC7_UNORM_BLOCK && props.imageFormatProperties.sampleCounts==VK_SAMPLE_COUNT_1_BIT);
    VkExternalImageFormatProperties external={.sType=VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
    props.pNext=&external;
    assert(getCompressedImageFormatProperties2(d->physicalDevice,&info,&props)==VK_ERROR_FORMAT_NOT_SUPPORTED);
    props.pNext=NULL;formats[1]=VK_FORMAT_BC6H_UFLOAT_BLOCK;
    assert(getCompressedImageFormatProperties2(d->physicalDevice,&info,&props)==VK_ERROR_FORMAT_NOT_SUPPORTED);
    tests++;
}

int main(void) {
#ifdef __ANDROID__
    void* lib=dlopen("libvulkan.so",RTLD_NOW);
#else
    void* lib=dlopen("libvulkan.so.1",RTLD_NOW);
#endif
    assert(lib);initVulkanWrapper(&vulkanWrapper,lib);
    VkApplicationInfo app={.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO,.apiVersion=VK_API_VERSION_1_1};
    VkInstanceCreateInfo ii={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pApplicationInfo=&app};
    VkInstance instance;CHECK(vulkanWrapper.vkCreateInstance(&ii,NULL,&instance));loadVulkanInstanceFuncs(&vulkanWrapper,instance);
    uint32_t count=1;VkPhysicalDevice physical;CHECK(vulkanWrapper.vkEnumeratePhysicalDevices(instance,&count,&physical));
    uint32_t familyCount=0;vulkanWrapper.vkGetPhysicalDeviceQueueFamilyProperties(physical,&familyCount,NULL);
    VkQueueFamilyProperties families[familyCount];vulkanWrapper.vkGetPhysicalDeviceQueueFamilyProperties(physical,&familyCount,families);
    uint32_t family=0;while(family<familyCount&&!(families[family].queueFlags&VK_QUEUE_COMPUTE_BIT))family++;assert(family<familyCount);
    float priority=1;VkDeviceQueueCreateInfo qi={.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,.queueFamilyIndex=family,.queueCount=1,.pQueuePriorities=&priority};
    VkDeviceCreateInfo di={.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.queueCreateInfoCount=1,.pQueueCreateInfos=&qi};
    VkDevice device;CHECK(vulkanWrapper.vkCreateDevice(physical,&di,NULL,&device));loadVulkanDeviceFuncs(&vulkanWrapper,device);
    VkQueue queue;vulkanWrapper.vkGetDeviceQueue(device,family,0,&queue);
    VkContext context={0};TextureDecoder* d=calloc(1,sizeof(*d));d->device=device;d->physicalDevice=physical;d->context=&context;
    vulkanWrapper.vkGetPhysicalDeviceMemoryProperties(physical,&d->memoryProperties);vulkanWrapper.vkGetPhysicalDeviceProperties(physical,&d->properties);
    d->queueFamilyCount=familyCount;d->queueFlags=calloc(familyCount,sizeof(*d->queueFlags));for(uint32_t i=0;i<familyCount;i++)d->queueFlags[i]=families[i].queueFlags;
    CHECK(initCompute(d));printf("GPU=%s\n",d->properties.deviceName);
    VkCommandPoolCreateInfo pi={.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT,.queueFamilyIndex=family};
    VkCommandPool pool;CHECK(vulkanWrapper.vkCreateCommandPool(device,&pi,NULL,&pool));TextureDecoder_addPool(d,pool,family);
    for(VkFormat fmt=VK_FORMAT_BC1_RGB_UNORM_BLOCK;fmt<=VK_FORMAT_BC7_SRGB_BLOCK;fmt++) {
        for(int i=0;i<6;i++)runUpload(d,queue,pool,fmt,i%2?7:16,i%2?5:16,false,i%3?0:20,1,1,NULL);
    }
    for(VkFormat fmt=VK_FORMAT_BC1_RGB_UNORM_BLOCK;fmt<=VK_FORMAT_BC7_SRGB_BLOCK;fmt++)runUpload(d,queue,pool,fmt,7,5,true,12,2,1,NULL);
    runUpload(d,queue,pool,VK_FORMAT_BC7_UNORM_BLOCK,7,5,true,12,1,3,NULL);
    runUpload(d,queue,pool,VK_FORMAT_BC6H_SFLOAT_BLOCK,7,5,true,12,1,3,NULL);
    runUpload(d,queue,pool,VK_FORMAT_BC7_UNORM_BLOCK,16,16,true,0,1,1,NULL);
    runUpload(d,queue,pool,VK_FORMAT_BC1_RGB_UNORM_BLOCK,513,257,true,520,2,1,NULL);
    runUpload(d,queue,pool,VK_FORMAT_BC6H_SFLOAT_BLOCK,513,257,true,520,1,1,NULL);
    runStateUploads(d,queue,pool);
    runRecordingFailures(d,pool);runLifetimeFailures(d,pool);
    TextureDecoder_resetPool(d,pool,true);vulkanWrapper.vkDestroyCommandPool(device,pool,NULL);TextureDecoder_destroy(d);
    vulkanWrapper.vkDestroyDevice(device,NULL);vulkanWrapper.vkDestroyInstance(instance,NULL);dlclose(lib);
    printf("PASS %u upload cases, CPU/GPU byte comparisons, late host writes, resubmit, mips/arrays/3D/edges/stride, compressed readback and image copy (v1/v2), graphics-state readback through RPC, secondary/compute-state/parallel CPU, cleanup\n",tests);return 0;
}
