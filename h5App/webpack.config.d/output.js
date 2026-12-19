// h5App.js 是宿主可执行入口，不作为 UMD 库覆盖 shared 业务包挂载的全局对象
config.output = config.output || {};
config.output.libraryTarget = undefined;
config.output.library = undefined;
config.output.iife = true;
