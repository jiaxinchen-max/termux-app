/* Real RPC handlers and real drawing across the decoder's injected compute.
 * Included by decoder_vulkan_test.c to share its production decoder fixture. */
#include "request_handler.h"
#include "state_vertex.h"
#include "state_fragment.h"

bool vortekSerializerCastVkObject = true;
typedef struct GraphicsProbe {
    VkPipelineLayout layout;
    VkDescriptorSetLayout setLayout;
    VkDescriptorPool descriptorPool;
    VkDescriptorSet set;
    VkPipeline pipeline;
    VkRenderPass renderPass;
    VkFramebuffer framebuffer;
    VkImage image;
    VkImageView view;
    VkDeviceMemory memory;
    TextureDecoder_Buffer uniform, pixels;
    VkCommandBuffer secondary;
    VkShaderStageFlags stages;
} GraphicsProbe;

static void rpcPush(TextureDecoder* d, VkCommandBuffer cb, VkPipelineLayout layout,
                    VkShaderStageFlags stages, const float color[4]) {
    char data[128];
    vt_serialize_vkCmdPushConstants(cb,layout,stages,0,16,color,data);
    d->context->inputBuffer=data;
    vt_handle_vkCmdPushConstants(d->context);
    d->context->inputBuffer=NULL;
}

static void rpcBindPipeline(TextureDecoder* d, VkCommandBuffer cb, VkPipelineBindPoint point, VkPipeline pipeline) {
    char data[64];vt_serialize_vkCmdBindPipeline(cb,point,pipeline,data);
    d->context->inputBuffer=data;vt_handle_vkCmdBindPipeline(d->context);d->context->inputBuffer=NULL;
}

static void probeBeforeUpload(TextureDecoder* d, VkCommandBuffer cb, GraphicsProbe* p) {
    if(p->secondary) {
        /* A genuine compute binding existed, then ExecuteCommands invalidates it.
         * The app rebinds its graphics state below, as Vulkan requires. */
        rpcBindPipeline(d,cb,VK_PIPELINE_BIND_POINT_COMPUTE,d->pipelines[2]);
        char data[64];vt_serialize_vkCmdExecuteCommands(cb,1,&p->secondary,data);
        d->context->inputBuffer=data;vt_handle_vkCmdExecuteCommands(d->context);d->context->inputBuffer=NULL;
    }
    rpcBindPipeline(d,cb,VK_PIPELINE_BIND_POINT_GRAPHICS,p->pipeline);
    char data[128];vt_serialize_vkCmdBindDescriptorSets(cb,VK_PIPELINE_BIND_POINT_GRAPHICS,p->layout,0,1,&p->set,0,NULL,data);
    d->context->inputBuffer=data;vt_handle_vkCmdBindDescriptorSets(d->context);d->context->inputBuffer=NULL;
    float color[]={1,0.5f,0.25f,1};rpcPush(d,cb,p->layout,p->stages,color);
}

static void probeAfterUpload(TextureDecoder* d, VkCommandBuffer cb, GraphicsProbe* p) {
    /* No rebinding here: decoder compute must leave graphics state intact. */
    VkRenderPassBeginInfo begin={.sType=VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO,.renderPass=p->renderPass,
        .framebuffer=p->framebuffer,.renderArea={{0,0},{1,1}}};
    vulkanWrapper.vkCmdBeginRenderPass(cb,&begin,VK_SUBPASS_CONTENTS_INLINE);
    vulkanWrapper.vkCmdDraw(cb,3,1,0,0);vulkanWrapper.vkCmdEndRenderPass(cb);
    VkBufferImageCopy copy={.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},.imageExtent={1,1,1}};
    vulkanWrapper.vkCmdCopyImageToBuffer(cb,p->image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,p->pixels.buffer,1,&copy);
    VkMemoryBarrier host={.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER,.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,.dstAccessMask=VK_ACCESS_HOST_READ_BIT};
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,1,&host,0,NULL,0,NULL);
    (void)d;
}

static void probeVerify(GraphicsProbe* p) {
    const uint8_t expected[]={128,128,64,255};
    const uint8_t* actual=p->pixels.mapping;
    for(int i=0;i<4;i++)if(abs((int)actual[i]-expected[i])>1) {
        fprintf(stderr,"GRAPHICS STATE LOST stages=%#x secondary=%d channel=%d actual=%u expected=%u\n",
            p->stages,!!p->secondary,i,actual[i],expected[i]);abort();
    }
}

static void createProbe(TextureDecoder* d, GraphicsProbe* p) {
    VkDevice device=d->device;
    CHECK(createBuffer(d,&p->uniform,16,VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT,true));
    float multiplier[]={0.5f,1,1,1};memcpy(p->uniform.mapping,multiplier,16);
    CHECK(createBuffer(d,&p->pixels,4,VK_BUFFER_USAGE_TRANSFER_DST_BIT,true));
    VkDescriptorSetLayoutBinding binding={.binding=0,.descriptorType=VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER,
        .descriptorCount=1,.stageFlags=VK_SHADER_STAGE_FRAGMENT_BIT};
    VkDescriptorSetLayoutCreateInfo setInfo={.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO,.bindingCount=1,.pBindings=&binding};
    CHECK(vulkanWrapper.vkCreateDescriptorSetLayout(device,&setInfo,NULL,&p->setLayout));
    /* Same stage rule as the server pipeline-layout handler. */
    VkPushConstantRange range={.stageFlags=p->stages|((p->stages&VK_SHADER_STAGE_VERTEX_BIT)?VK_SHADER_STAGE_FRAGMENT_BIT:0),.size=16};
    VkPipelineLayoutCreateInfo layout={.sType=VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO,.setLayoutCount=1,
        .pSetLayouts=&p->setLayout,.pushConstantRangeCount=1,.pPushConstantRanges=&range};
    CHECK(vulkanWrapper.vkCreatePipelineLayout(device,&layout,NULL,&p->layout));
    VkDescriptorPoolSize size={VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER,1};
    VkDescriptorPoolCreateInfo pool={.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO,.maxSets=1,.poolSizeCount=1,.pPoolSizes=&size};
    CHECK(vulkanWrapper.vkCreateDescriptorPool(device,&pool,NULL,&p->descriptorPool));
    VkDescriptorSetAllocateInfo sets={.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO,.descriptorPool=p->descriptorPool,
        .descriptorSetCount=1,.pSetLayouts=&p->setLayout};
    CHECK(vulkanWrapper.vkAllocateDescriptorSets(device,&sets,&p->set));
    VkDescriptorBufferInfo buffer={p->uniform.buffer,0,16};
    VkWriteDescriptorSet write={.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET,.dstSet=p->set,.dstBinding=0,
        .descriptorCount=1,.descriptorType=VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER,.pBufferInfo=&buffer};
    vulkanWrapper.vkUpdateDescriptorSets(device,1,&write,0,NULL);
    VkImageCreateInfo image={.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,.imageType=VK_IMAGE_TYPE_2D,.format=VK_FORMAT_R8G8B8A8_UNORM,
        .extent={1,1,1},.mipLevels=1,.arrayLayers=1,.samples=VK_SAMPLE_COUNT_1_BIT,
        .tiling=VK_IMAGE_TILING_OPTIMAL,.usage=VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT};
    CHECK(vulkanWrapper.vkCreateImage(device,&image,NULL,&p->image));
    VkMemoryRequirements req;vulkanWrapper.vkGetImageMemoryRequirements(device,p->image,&req);
    uint32_t type=0;while(!(req.memoryTypeBits&(1u<<type)))type++;
    VkMemoryAllocateInfo memory={.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.allocationSize=req.size,.memoryTypeIndex=type};
    CHECK(vulkanWrapper.vkAllocateMemory(device,&memory,NULL,&p->memory));CHECK(vulkanWrapper.vkBindImageMemory(device,p->image,p->memory,0));
    VkImageViewCreateInfo view={.sType=VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO,.image=p->image,.viewType=VK_IMAGE_VIEW_TYPE_2D,
        .format=VK_FORMAT_R8G8B8A8_UNORM,.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1}};
    CHECK(vulkanWrapper.vkCreateImageView(device,&view,NULL,&p->view));
    VkAttachmentDescription attachment={.format=VK_FORMAT_R8G8B8A8_UNORM,.samples=VK_SAMPLE_COUNT_1_BIT,
        .loadOp=VK_ATTACHMENT_LOAD_OP_DONT_CARE,.storeOp=VK_ATTACHMENT_STORE_OP_STORE,
        .initialLayout=VK_IMAGE_LAYOUT_UNDEFINED,.finalLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL};
    VkAttachmentReference ref={0,VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription subpass={.pipelineBindPoint=VK_PIPELINE_BIND_POINT_GRAPHICS,.colorAttachmentCount=1,.pColorAttachments=&ref};
    VkSubpassDependency dependencies[]={
        {.srcSubpass=VK_SUBPASS_EXTERNAL,.dstSubpass=0,.srcStageMask=VK_PIPELINE_STAGE_TRANSFER_BIT,.dstStageMask=VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
         .srcAccessMask=VK_ACCESS_TRANSFER_READ_BIT,.dstAccessMask=VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT},
        {.srcSubpass=0,.dstSubpass=VK_SUBPASS_EXTERNAL,.srcStageMask=VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,.dstStageMask=VK_PIPELINE_STAGE_TRANSFER_BIT,
         .srcAccessMask=VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT}};
    VkRenderPassCreateInfo render={.sType=VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO,.attachmentCount=1,.pAttachments=&attachment,
        .subpassCount=1,.pSubpasses=&subpass,.dependencyCount=2,.pDependencies=dependencies};
    CHECK(vulkanWrapper.vkCreateRenderPass(device,&render,NULL,&p->renderPass));
    VkFramebufferCreateInfo fb={.sType=VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO,.renderPass=p->renderPass,
        .attachmentCount=1,.pAttachments=&p->view,.width=1,.height=1,.layers=1};
    CHECK(vulkanWrapper.vkCreateFramebuffer(device,&fb,NULL,&p->framebuffer));
    VkShaderModule modules[2];const uint32_t* code[]={state_vertex_spv,state_fragment_spv};
    size_t lengths[]={sizeof(state_vertex_spv),sizeof(state_fragment_spv)};
    VkPipelineShaderStageCreateInfo stages[2];
    for(int i=0;i<2;i++) {
        VkShaderModuleCreateInfo info={.sType=VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,.codeSize=lengths[i],.pCode=code[i]};
        CHECK(vulkanWrapper.vkCreateShaderModule(device,&info,NULL,&modules[i]));
        stages[i]=(VkPipelineShaderStageCreateInfo){.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,
            .stage=i?VK_SHADER_STAGE_FRAGMENT_BIT:VK_SHADER_STAGE_VERTEX_BIT,.module=modules[i],.pName="main"};
    }
    VkPipelineVertexInputStateCreateInfo vertex={.sType=VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    VkPipelineInputAssemblyStateCreateInfo assembly={.sType=VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO,.topology=VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST};
    VkViewport vp={0,0,1,1,0,1};VkRect2D scissor={{0,0},{1,1}};
    VkPipelineViewportStateCreateInfo viewport={.sType=VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO,.viewportCount=1,.pViewports=&vp,.scissorCount=1,.pScissors=&scissor};
    VkPipelineRasterizationStateCreateInfo raster={.sType=VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO,.polygonMode=VK_POLYGON_MODE_FILL,.lineWidth=1};
    VkPipelineMultisampleStateCreateInfo ms={.sType=VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO,.rasterizationSamples=VK_SAMPLE_COUNT_1_BIT};
    VkPipelineColorBlendAttachmentState color={.colorWriteMask=15};
    VkPipelineColorBlendStateCreateInfo blend={.sType=VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO,.attachmentCount=1,.pAttachments=&color};
    VkGraphicsPipelineCreateInfo pipeline={.sType=VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO,.stageCount=2,.pStages=stages,
        .pVertexInputState=&vertex,.pInputAssemblyState=&assembly,.pViewportState=&viewport,.pRasterizationState=&raster,
        .pMultisampleState=&ms,.pColorBlendState=&blend,.layout=p->layout,.renderPass=p->renderPass};
    CHECK(vulkanWrapper.vkCreateGraphicsPipelines(device,VK_NULL_HANDLE,1,&pipeline,NULL,&p->pipeline));
    for(int i=0;i<2;i++)vulkanWrapper.vkDestroyShaderModule(device,modules[i],NULL);
}

static void destroyProbe(TextureDecoder* d, GraphicsProbe* p) {
    vulkanWrapper.vkDestroyPipeline(d->device,p->pipeline,NULL);
    vulkanWrapper.vkDestroyFramebuffer(d->device,p->framebuffer,NULL);vulkanWrapper.vkDestroyRenderPass(d->device,p->renderPass,NULL);
    vulkanWrapper.vkDestroyImageView(d->device,p->view,NULL);vulkanWrapper.vkDestroyImage(d->device,p->image,NULL);vulkanWrapper.vkFreeMemory(d->device,p->memory,NULL);
    vulkanWrapper.vkDestroyDescriptorPool(d->device,p->descriptorPool,NULL);vulkanWrapper.vkDestroyPipelineLayout(d->device,p->layout,NULL);
    vulkanWrapper.vkDestroyDescriptorSetLayout(d->device,p->setLayout,NULL);destroyBuffer(d,&p->uniform);destroyBuffer(d,&p->pixels);
}

static void runComputeGuards(TextureDecoder* d, VkCommandPool pool, GraphicsProbe* p) {
    VkImageCreateInfo ci={.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,.imageType=VK_IMAGE_TYPE_2D,
        .format=VK_FORMAT_BC3_UNORM_BLOCK,.extent={8,8,1},.mipLevels=1,.arrayLayers=1,
        .samples=VK_SAMPLE_COUNT_1_BIT,.tiling=VK_IMAGE_TILING_OPTIMAL,.usage=VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT};
    VkImage image;CHECK(TextureDecoder_createImage(d,&ci,&image));
    TextureDecoder_Buffer source={0};CHECK(createBuffer(d,&source,64,VK_BUFFER_USAGE_TRANSFER_SRC_BIT|VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,false));
    TextureDecoder_bufferUsage(d,source.buffer,VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
    ResourceMemory memory={.fd=-1,.allocationSize=64};TextureDecoder_addBoundBuffer(d,&memory,source.buffer,0);
    VkPipelineLayout pushLayouts[2];
    for(int i=0;i<2;i++) {
        VkPushConstantRange range={.stageFlags=VK_SHADER_STAGE_COMPUTE_BIT|(i?VK_SHADER_STAGE_VERTEX_BIT|VK_SHADER_STAGE_FRAGMENT_BIT:0),.size=16};
        VkPipelineLayoutCreateInfo layout={.sType=VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO,.pushConstantRangeCount=1,.pPushConstantRanges=&range};
        CHECK(vulkanWrapper.vkCreatePipelineLayout(d->device,&layout,NULL,&pushLayouts[i]));
    }
    VkCommandBufferAllocateInfo ai={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,
        .level=VK_COMMAND_BUFFER_LEVEL_PRIMARY,.commandBufferCount=1};
    VkCommandBuffer cb;CHECK(vulkanWrapper.vkAllocateCommandBuffers(d->device,&ai,&cb));TextureDecoder_addCommand(d,cb,&ai);
    for(int scenario=0;scenario<6;scenario++) {
        CHECK(vulkanWrapper.vkResetCommandBuffer(cb,0));
        VkCommandBufferBeginInfo begin={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        CHECK(vulkanWrapper.vkBeginCommandBuffer(cb,&begin));TextureDecoder_beginCommand(d,cb,0);
        float color[]={1,0.5f,0.25f,1};uint32_t expected=TEXTURE_DECODER_COMPUTE_PIPELINE;
        if(scenario==1) {
            char data[128];vt_serialize_vkCmdBindDescriptorSets(cb,VK_PIPELINE_BIND_POINT_COMPUTE,p->layout,0,1,&p->set,0,NULL,data);
            d->context->inputBuffer=data;vt_handle_vkCmdBindDescriptorSets(d->context);d->context->inputBuffer=NULL;
            expected=TEXTURE_DECODER_COMPUTE_DESCRIPTORS;
        } else if(scenario==2 || scenario==3) {
            rpcPush(d,cb,pushLayouts[scenario-2],VK_SHADER_STAGE_COMPUTE_BIT|(scenario==3?VK_SHADER_STAGE_VERTEX_BIT|VK_SHADER_STAGE_FRAGMENT_BIT:0),color);
            expected=TEXTURE_DECODER_COMPUTE_CONSTANTS;
        } else {
            rpcBindPipeline(d,cb,VK_PIPELINE_BIND_POINT_COMPUTE,d->pipelines[2]);
            if(scenario==4)rpcPush(d,cb,p->layout,p->stages,color); /* graphics cannot clear valid compute */
            if(scenario==5) {
                char data[64];vt_serialize_vkCmdExecuteCommands(cb,1,&p->secondary,data);
                d->context->inputBuffer=data;vt_handle_vkCmdExecuteCommands(d->context);d->context->inputBuffer=NULL;
                rpcBindPipeline(d,cb,VK_PIPELINE_BIND_POINT_COMPUTE,d->pipelines[2]); /* fresh state must be guarded */
            }
        }
        VkBufferImageCopy region={.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},.imageExtent={8,8,1}};
        TextureDecoder_copyBufferToImage(d,cb,source.buffer,image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&region);
        assert(TextureDecoder_commandResult(d,cb)==VK_ERROR_FEATURE_NOT_PRESENT);
        TextureDecoder_Command* c=command(d,cb);assert(c->computeStateUsed==expected && !c->jobs);
        CHECK(vulkanWrapper.vkEndCommandBuffer(cb));
        TextureDecoder_resetCommand(d,cb,false);assert(!c->computeStateUsed && !c->error && !c->jobs);
        tests++;
    }
    TextureDecoder_resetCommand(d,cb,true);vulkanWrapper.vkFreeCommandBuffers(d->device,pool,1,&cb);
    for(int i=0;i<2;i++)vulkanWrapper.vkDestroyPipelineLayout(d->device,pushLayouts[i],NULL);
    TextureDecoder_destroyImage(d,image);TextureDecoder_removeBoundBuffer(d,source.buffer);TextureDecoder_bufferUsage(d,source.buffer,0);destroyBuffer(d,&source);
}

static void runStateUploads(TextureDecoder*, VkQueue, VkCommandPool);
