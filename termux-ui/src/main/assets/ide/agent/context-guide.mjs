/** Only exact Markdown sections in the project root can replace built-in rules. */
function sections(source){
  const text=source.replace(/\r\n/g,'\n');
  const root={heading:'',level:0,start:0,body:0,end:text.length,children:[]},stack=[root];
  let offset=0,fence;
  for(const raw of text.match(/[^\n]*\n|[^\n]+$/g)??[]){
    const line=raw.replace(/\n$/,'');
    if(fence){
      const close=line.match(/^ {0,3}(`+|~+)[ \t]*$/);
      if(close&&close[1][0]===fence[0]&&close[1].length>=fence.length)fence=undefined;
    }else{
      const open=line.match(/^ {0,3}(`{3,}|~{3,})(.*)$/);
      if(open){
        if(open[1][0]==='`'&&open[2].includes('`'))return;
        fence=open[1];
      }else{
        // Unsupported wrappers/setext headings could change a section's scope.
        if(/\r|^ {0,3}<|^ {0,3}(?:=+|-+)[ \t]*$/.test(line))return;
        const heading=line.match(/^(#{1,6})[ \t]+\S/);
        if(heading){
          const level=heading[1].length;
          while(stack.at(-1).level>=level)stack.pop().end=offset;
          const parent=stack.at(-1);
          if(parent.children.some(child=>child.heading===raw))return;
          const node={heading:raw,level,start:offset,body:offset+raw.length,end:text.length,children:[]};
          parent.children.push(node);stack.push(node);
        }
      }
    }
    offset+=raw.length;
  }
  if(fence||!root.children.length)return;
  const leaves=[];
  function visit(node,ancestors){
    if(node.children.length){
      const context=[...ancestors,[node.heading,text.slice(node.body,node.children[0].start)]];
      for(const child of node.children)visit(child,context);
    }else leaves.push({node,key:JSON.stringify([...ancestors,[node.heading,text.slice(node.body,node.end)]])});
  }
  visit(root,[]);
  return {text,root,leaves};
}

export function distinctToolchainGuide(guide,rootInstructions=''){
  const original=sections(guide),project=sections(rootInstructions);
  if(!original||!project)return {text:guide,removed:0};
  const existing=new Set(project.leaves.map(leaf=>leaf.key));
  const removed=new Set(original.leaves.filter(leaf=>existing.has(leaf.key)).map(leaf=>leaf.node));
  if(!removed.size)return {text:guide,removed:0};
  function render(node){
    if(!node.children.length)return removed.has(node)?'':original.text.slice(node.start,node.end);
    const children=node.children.map(render).join('');
    // Empty ancestor headings and their identical preambles are also redundant.
    return children?original.text.slice(node.start,node.children[0].start)+children:'';
  }
  return {text:render(original.root),removed:removed.size};
}
