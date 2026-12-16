import readme from '../../README.md?raw'

/** The feature list of the README, so that there is one list to maintain. */
export const coverage = readme.split('## Protocol coverage\n')[1]!.split('\n## ')[0]!.trim()
