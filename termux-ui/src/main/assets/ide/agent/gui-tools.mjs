const ideActions=['move','click','double_click','drag','scroll','touch_tap','touch_swipe','text','key'];

export function guiInputSchema(Type,routing={},actions=ideActions){
  const action=(...values)=>Type.Optional(Type.Union(values.map(value=>Type.Literal(value))));
  const pixel=()=>Type.Optional(Type.Integer({minimum:0}));
  return Type.Object({
    ...routing,
    frame_id:Type.String({maxLength:100}),
    action:Type.Union(actions.map(value=>Type.Literal(value))),
    x:pixel(),
    y:pixel(),
    to_x:pixel(),
    to_y:pixel(),
    button:action('left','middle','right'),
    duration_ms:Type.Optional(Type.Integer({minimum:50,maximum:5000})),
    ...(actions.includes('scroll')?{delta_x:Type.Optional(Type.Integer()),delta_y:Type.Optional(Type.Integer())}:{}),
    text:Type.Optional(Type.String({maxLength:4096})),
    key:Type.Optional(Type.String({maxLength:500})),
    modifiers:Type.Optional(Type.Array(Type.Union(['Ctrl','Alt','Shift','Meta'].map(value=>Type.Literal(value))),{maxItems:4,uniqueItems:true}))
  });
}

export function guiImageResult(value){
  if(value.data===undefined)return {content:[{type:'text',text:JSON.stringify(value)}]};
  const {data,mime_type,...metadata}=value;
  if(mime_type!=='image/jpeg'||typeof data!=='string'||data.length>327680||!data.startsWith('/9j/')||!/^[A-Za-z0-9+/]+={0,2}$/.test(data))throw new Error('截图数据无效');
  return {content:[{type:'text',text:JSON.stringify(metadata)},{type:'image',data,mimeType:mime_type}]};
}
