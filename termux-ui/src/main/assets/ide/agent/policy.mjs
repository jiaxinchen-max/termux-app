import fs from 'node:fs';
import path from 'node:path';

export const GREP_GLOB = '!**/{.git/**,.ssh/**,.env,.env.*,.npmrc,.netrc,.pypirc,*.jks,*.keystore,*.pem,*.key}';

export function projectPolicy(directory) {
  const root = fs.realpathSync(directory);
  const inside = file => file === root || file.startsWith(root + path.sep);
  return value => {
    const target = path.resolve(root, value || '.');
    if (!inside(target)) throw new Error('工具路径必须位于当前项目内');
    let ancestor = target;
    while (true) {
      try { fs.lstatSync(ancestor); break; }
      catch (error) { if (error.code !== 'ENOENT') throw error; ancestor = path.dirname(ancestor); }
    }
    const real = fs.realpathSync(ancestor);
    if (!inside(real)) throw new Error('不允许通过符号链接访问项目外文件');
    const protectedPath = candidate => path.relative(root, candidate).split(path.sep).some(p =>
      ['.git','.ssh','.npmrc','.netrc','.pypirc'].includes(p) || p === '.env' || p.startsWith('.env.') || /\.(jks|keystore|pem|key)$/i.test(p));
    if (protectedPath(target) || protectedPath(path.join(real,path.relative(ancestor,target))))
      throw new Error('不允许读取凭据或 Git 内部文件');
    return target;
  };
}
